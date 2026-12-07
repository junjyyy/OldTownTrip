package com.oldtown.trip.experiment;

import com.oldtown.trip.data.PoiRepository;
import com.oldtown.trip.data.entity.PlanResult;
import com.oldtown.trip.data.entity.TestCase;
import com.oldtown.trip.data.mapper.PlanResultMapper;
import com.oldtown.trip.infra.routing.CachedTravelMatrix;
import com.oldtown.trip.plan.PlanCommand;
import com.oldtown.trip.plan.PlanOutcome;
import com.oldtown.trip.plan.PlanService;
import com.oldtown.trip.planner.core.ItineraryAssembler;
import com.oldtown.trip.planner.core.TimelineSimulator;
import com.oldtown.trip.planner.core.TspTwSolver;
import com.oldtown.trip.planner.model.DailyPlan;
import com.oldtown.trip.planner.model.Itinerary;
import com.oldtown.trip.planner.model.PlanMetrics;
import com.oldtown.trip.planner.model.PlannerPoi;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 对比实验执行器：同一批用例跑不同算法，记录指标。
 *
 * <p>这是答辩最有说服力的部分 —— 不是"我觉得我的算法好"，
 * 而是"6 个用例、3 种算法、7 个指标，数据在这儿"。
 *
 * <h3>三种算法</h3>
 * <ol>
 *   <li><b>manual</b>（人工规则基线）：按评分从高到低直接走，<b>完全不做路径优化</b>。
 *       这就是"没有算法时人会怎么排"。用它对比才能说明 2-opt 的价值。</li>
 *   <li><b>two_opt</b>（本项目，生产路径）：最近邻构造 + 2-opt 改进，每步校验时间窗。</li>
 *   <li><b>ortools</b>（对照基线）：用 Google OR-Tools 的 Routing 库求最优顺序；
 *       native 库（jniortools.dll）缺失时如实标注"跳过"，而不是编数据。</li>
 * </ol>
 */
@Service
public class ExperimentService {

    private static final Logger log = LoggerFactory.getLogger(ExperimentService.class);

    private final PlanService planService;
    private final PoiRepository repository;
    private final CachedTravelMatrix matrix;
    private final PlanResultMapper planResultMapper;
    private final ObjectMapper objectMapper;

    public ExperimentService(PlanService planService,
                             PoiRepository repository,
                             CachedTravelMatrix matrix,
                             PlanResultMapper planResultMapper,
                             ObjectMapper objectMapper) {
        this.planService = planService;
        this.repository = repository;
        this.matrix = matrix;
        this.planResultMapper = planResultMapper;
        this.objectMapper = objectMapper;
    }

    /** 跑全部用例的对比实验。 */
    public List<ExperimentRow> runAll() {
        List<ExperimentRow> rows = new ArrayList<>();
        for (TestCase tc : repository.allTestCases()) {
            rows.addAll(runOne(tc));
        }
        return rows;
    }

    /** 跑单个用例的三种算法。 */
    public List<ExperimentRow> runOne(TestCase tc) {
        List<ExperimentRow> rows = new ArrayList<>();

        // ---- 分层 2-opt（生产算法）----
        rows.add(runTwoOpt(tc));

        // ---- 人工规则基线（无优化）----
        rows.add(runManual(tc));

        // ---- OR-Tools 对照（真实接入）----
        rows.add(runOrtools(tc));

        return rows;
    }

    // ==================== 算法一：2-opt（生产） ====================

    private ExperimentRow runTwoOpt(TestCase tc) {
        long start = System.currentTimeMillis();
        try {
            PlanOutcome outcome = planService.plan(toCommand(tc));
            long elapsed = System.currentTimeMillis() - start;

            PlanMetrics m = outcome.metrics();
            persist(tc, "two_opt", outcome.itinerary(), m, elapsed);
            return new ExperimentRow(tc.getName(), "two_opt", true, elapsed,
                    m.feasible(), m.totalTravelMinutes(), m.totalStops(),
                    m.ticketTotal(), m.budgetDeviation(), m.preferenceScore(), null);
        } catch (Exception e) {
            log.warn("two_opt 跑用例 {} 失败", tc.getName(), e);
            return ExperimentRow.failed(tc.getName(), "two_opt", e.getMessage());
        }
    }

    // ==================== 算法二：人工规则（基线） ====================

    /**
     * 人工规则基线：按评分从高到低直接走，不做任何路径优化。
     *
     * <p>实现上刻意"笨"：选评分最高的前 N 个，按评分顺序走，
     * 只用时间轴模拟器判断能不能走通（不能走通就跳过该点）。
     * 这样它和 2-opt 的差异就完全来自"顺序优化"，对比才干净。
     */
    private ExperimentRow runManual(TestCase tc) {
        long start = System.currentTimeMillis();
        try {
            int days = tc.getDays() == null ? 1 : tc.getDays();
            PlannerPoi hotel = repository.hotelAsDepot(tc.getHotelId() == null ? 1L : tc.getHotelId());
            List<PlannerPoi> all = repository.allAttractions();

            // 人工会先挑"有名的"，也就是评分高的
            List<PlannerPoi> sorted = new ArrayList<>(all);
            sorted.sort(Comparator.comparingDouble(PlannerPoi::rating).reversed());

            LocalTime dayStart = LocalTime.of(9, 0);
            LocalTime dayEnd = LocalTime.of(19, 0);
            int maxDaily = (int) Duration.between(dayStart, dayEnd).toMinutes();
            int perDay = Math.min(ItineraryAssembler.DEFAULT_MAX_STOPS_PER_DAY,
                    Math.max(1, (int) Math.ceil((double) sorted.size() / days)));

            TimelineSimulator simulator = new TimelineSimulator(matrix);
            List<DailyPlan> dailyPlans = new ArrayList<>();
            Set<Long> used = new HashSet<>();

            for (int d = 1; d <= days; d++) {
                // 按评分顺序取前 perDay 个，不换顺序
                List<PlannerPoi> seq = sorted.stream()
                        .filter(p -> !used.contains(p.id()))
                        .limit(perDay)
                        .toList();
                DailyPlan plan = simulator.simulate(hotel, seq, dayStart, dayEnd, maxDaily, d);
                dailyPlans.add(plan);
                seq.forEach(p -> used.add(p.id()));
            }

            long elapsed = System.currentTimeMillis() - start;
            Itinerary itinerary = new Itinerary(hotel, dailyPlans,
                    dailyPlans.stream().allMatch(DailyPlan::feasible), List.of());

            ItineraryAssembler assembler = new ItineraryAssembler(matrix,
                    TspTwSolver.PreferenceWeights.NEUTRAL);
            PlanMetrics m = assembler.measure(itinerary, toRequest(tc),
                    elapsed, 0);

            persist(tc, "manual", itinerary, m, elapsed);
            return new ExperimentRow(tc.getName(), "manual", true, elapsed,
                    m.feasible(), m.totalTravelMinutes(), m.totalStops(),
                    m.ticketTotal(), m.budgetDeviation(), m.preferenceScore(), null);
        } catch (Exception e) {
            log.warn("manual 跑用例 {} 失败", tc.getName(), e);
            return ExperimentRow.failed(tc.getName(), "manual", e.getMessage());
        }
    }

    // ==================== 算法三：OR-Tools（对照） ====================

    /**
     * OR-Tools 对照基线：同一批候选景点，用 OR-Tools 的 Routing 库解单日 TSP-TW，
     * 得到最优访问顺序，再交给本项目的时间轴模拟器出指标。
     *
     * <p>与 manual 的区别：manual 按评分排序完全不优化，ortools 用整数规划 /
     * 局部搜索求总交通时间最短的顺序；与 two_opt 的区别是顺序来自"成熟求解器"
     * 而非"手写最近邻 + 2-opt"。三者同口径，才能说明 two_opt 的性价比。
     */
    private ExperimentRow runOrtools(TestCase tc) {
        long start = System.currentTimeMillis();
        try {
            int days = tc.getDays() == null ? 1 : tc.getDays();
            PlannerPoi hotel = repository.hotelAsDepot(tc.getHotelId() == null ? 1L : tc.getHotelId());
            List<PlannerPoi> all = repository.allAttractions();

            LocalTime dayStart = LocalTime.of(9, 0);
            LocalTime dayEnd = LocalTime.of(19, 0);
            int maxDaily = (int) Duration.between(dayStart, dayEnd).toMinutes();
            int perDay = Math.min(ItineraryAssembler.DEFAULT_MAX_STOPS_PER_DAY,
                    Math.max(1, (int) Math.ceil((double) all.size() / days)));

            TimelineSimulator simulator = new TimelineSimulator(matrix);
            OrtoolsBaselineSolver ortools = new OrtoolsBaselineSolver(matrix);
            List<DailyPlan> dailyPlans = new ArrayList<>();
            Set<Long> used = new HashSet<>();

            for (int d = 1; d <= days; d++) {
                List<PlannerPoi> candidates = all.stream()
                        .filter(p -> !used.contains(p.id()))
                        .toList();
                // OR-Tools 给出最多 perDay 个点的最优顺序
                List<PlannerPoi> seq = ortools.solve(hotel, candidates, dayStart, dayEnd, maxDaily);
                if (seq.size() > perDay) {
                    seq = seq.subList(0, perDay);
                }
                DailyPlan plan = simulator.simulate(hotel, seq, dayStart, dayEnd, maxDaily, d);
                dailyPlans.add(plan);
                seq.forEach(p -> used.add(p.id()));
            }

            long elapsed = System.currentTimeMillis() - start;
            Itinerary itinerary = new Itinerary(hotel, dailyPlans,
                    dailyPlans.stream().allMatch(DailyPlan::feasible), List.of());

            ItineraryAssembler assembler = new ItineraryAssembler(matrix,
                    TspTwSolver.PreferenceWeights.NEUTRAL);
            PlanMetrics m = assembler.measure(itinerary, toRequest(tc), elapsed, 0);

            persist(tc, "ortools", itinerary, m, elapsed);
            return new ExperimentRow(tc.getName(), "ortools", true, elapsed,
                    m.feasible(), m.totalTravelMinutes(), m.totalStops(),
                    m.ticketTotal(), m.budgetDeviation(), m.preferenceScore(), null);
        } catch (LinkageError e) {
            // native 库（jniortools.dll）缺失或加载失败：如实标注，不编数据
            log.warn("ortools 跑用例 {} 失败（native 库不可用）：{}", tc.getName(), e.toString());
            return ExperimentRow.skipped(tc.getName(), "ortools",
                    "native 库不可用：" + e.getClass().getSimpleName());
        } catch (Exception e) {
            log.warn("ortools 跑用例 {} 失败", tc.getName(), e);
            return ExperimentRow.failed(tc.getName(), "ortools", e.getMessage());
        }
    }

    // ==================== 工具 ====================

    private PlanCommand toCommand(TestCase tc) {
        return new PlanCommand(null,
                tc.getDays(),
                tc.getBudget() == null ? null : tc.getBudget().doubleValue(),
                tc.getCompanion(),
                splitTags(tc.getTags()),
                List.of(),
                tc.getHotelId(),
                null, null, null,
                null, LocalTime.of(9, 0), LocalTime.of(19, 0), null);
    }

    private com.oldtown.trip.planner.model.TripRequest toRequest(TestCase tc) {
        int days = tc.getDays() == null ? 1 : tc.getDays();
        LocalTime start = LocalTime.of(9, 0);
        LocalTime end = LocalTime.of(19, 0);
        return new com.oldtown.trip.planner.model.TripRequest(
                days, java.time.LocalDate.now(),
                start, end,
                (int) Duration.between(start, end).toMinutes(),
                tc.getBudget() == null ? 0 : tc.getBudget().doubleValue(),
                tc.getCompanion(), splitTags(tc.getTags()),
                tc.getHotelId() == null ? 1L : tc.getHotelId(), List.of());
    }

    private void persist(TestCase tc, String algorithm, Itinerary itinerary,
                         PlanMetrics metrics, long elapsed) {
        try {
            PlanResult pr = new PlanResult();
            pr.setCaseId(tc.getId());
            pr.setAlgorithm(algorithm);
            pr.setItineraryJson(objectMapper.writeValueAsString(itinerary));
            pr.setMetricsJson(objectMapper.writeValueAsString(metrics));
            pr.setElapsedMs(elapsed);
            pr.setFeasible(metrics.feasible());
            planResultMapper.insert(pr);
        } catch (Exception e) {
            log.debug("实验结果落库失败（忽略）：{}", e.getMessage());
        }
    }

    private List<String> splitTags(String tags) {
        if (tags == null || tags.isBlank()) {
            return List.of();
        }
        return Arrays.stream(tags.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    /**
     * 一行实验结果。
     *
     * @param caseName        用例名
     * @param algorithm       manual / two_opt / ortools
     * @param success         是否成功执行
     * @param elapsedMs       耗时
     * @param feasible        解是否可行
     * @param travelMinutes   总交通时间
     * @param stops           总景点数
     * @param ticketTotal     门票总计
     * @param budgetDeviation 预算偏差
     * @param preferenceScore 偏好满足度
     * @param note            备注（跳过/失败原因）
     */
    public record ExperimentRow(
            String caseName,
            String algorithm,
            boolean success,
            long elapsedMs,
            boolean feasible,
            int travelMinutes,
            int stops,
            double ticketTotal,
            double budgetDeviation,
            double preferenceScore,
            String note
    ) {
        static ExperimentRow skipped(String caseName, String algorithm, String note) {
            return new ExperimentRow(caseName, algorithm, false, 0, false, 0, 0, 0, 0, 0, note);
        }

        static ExperimentRow failed(String caseName, String algorithm, String note) {
            return new ExperimentRow(caseName, algorithm, false, 0, false, 0, 0, 0, 0, 0,
                    "执行失败：" + note);
        }
    }
}
