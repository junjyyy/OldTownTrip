package com.oldtown.trip.experiment;

import com.google.ortools.constraintsolver.Assignment;
import com.google.ortools.constraintsolver.FirstSolutionStrategy;
import com.google.ortools.constraintsolver.LocalSearchMetaheuristic;
import com.google.ortools.constraintsolver.RoutingDimension;
import com.google.ortools.constraintsolver.RoutingIndexManager;
import com.google.ortools.constraintsolver.RoutingModel;
import com.google.ortools.constraintsolver.RoutingSearchParameters;
import com.oldtown.trip.planner.core.TravelMatrix;
import com.oldtown.trip.planner.model.Leg;
import com.oldtown.trip.planner.model.PlannerPoi;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * OR-Tools 对照基线：用 Google OR-Tools 的 Routing 库解单日 TSP-TW。
 *
 * <p>与生产路径（最近邻 + 2-opt）对比的唯一差异是"顺序怎么来"：
 * 这里把同一批候选景点丢给 OR-Tools，在开放时间窗 / 每日时长 / 结束时刻的
 * 硬约束下求总交通时间最小的访问顺序，再交给 {@code TimelineSimulator}
 * 用同一套规则重新推演，产出与另外两个算法口径一致的指标。
 *
 * <p>为什么不直接采信 OR-Tools 的时间轴：时间窗用整数分钟建模，而本项目
 * 的时间轴模拟器有更细的语义（早到等开门、地铁末班车）。让 OR-Tools 只负责
 * "给出顺序"，可行性仍由本项目自己的模拟器判定，三个算法才有可比性。
 *
 * <p>本类对 native 库加载失败不设防——由调用方捕获 {@link LinkageError}
 * 并降级标注"执行失败"，保持"外部依赖缺失时系统照常运行"的承诺。
 */
public final class OrtoolsBaselineSolver {

    /** 首次使用时加载 OR-Tools native 库（jniortools.dll）。失败会抛 LinkageError，由调用方处理。 */
    static {
        com.google.ortools.Loader.loadNativeLibraries();
    }

    /** OR-Tools 求解时间上限（秒）。单日 <=5 个点，3 秒绰绰有余。 */
    private static final int DEFAULT_TIME_LIMIT_SECONDS = 3;

    /** 允许 OR-Tools 丢弃实在排不进去的点的惩罚值（对应 two_opt 的"跳过不可行点"）。 */
    private static final long DROP_PENALTY = 1_000_000L;

    private final TravelMatrix matrix;
    private final int timeLimitSeconds;

    public OrtoolsBaselineSolver(TravelMatrix matrix) {
        this(matrix, DEFAULT_TIME_LIMIT_SECONDS);
    }

    public OrtoolsBaselineSolver(TravelMatrix matrix, int timeLimitSeconds) {
        this.matrix = matrix;
        this.timeLimitSeconds = timeLimitSeconds;
    }

    /**
     * 求解一天的访问顺序。
     *
     * @param depot          起点（酒店），不进入返回序列
     * @param candidates     候选景点
     * @param dayStart       当天出发时刻
     * @param dayEnd         当天结束时刻
     * @param maxDailyMinutes 每日时长上限（分钟）
     * @return 访问顺序（不含 depot）；无解返回空列表
     */
    public List<PlannerPoi> solve(PlannerPoi depot,
                                  List<PlannerPoi> candidates,
                                  LocalTime dayStart,
                                  LocalTime dayEnd,
                                  int maxDailyMinutes) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }

        List<PlannerPoi> nodes = new ArrayList<>();
        nodes.add(depot);
        nodes.addAll(candidates);
        int n = nodes.size();

        long horizon = Math.max(1, maxDailyMinutes);
        long dayEndMin = java.time.Duration.between(dayStart, dayEnd).toMinutes();

        RoutingIndexManager manager = new RoutingIndexManager(n, 1, 0);
        RoutingModel routing = new RoutingModel(manager);

        // cumulVar 表示"到达时刻"：把当前点的停留时长并入指向下一段的弧，
        // 于是 cumulVar[next] = 到达[next]，与本项目时间轴语义一致。
        final int transit = routing.registerTransitCallback((fromIndex, toIndex) -> {
            PlannerPoi a = nodes.get(manager.indexToNode(fromIndex));
            PlannerPoi b = nodes.get(manager.indexToNode(toIndex));
            Leg leg = matrix.between(a, b);
            return (long) leg.minutes() + a.visitMinutes();
        });

        routing.setArcCostEvaluatorOfAllVehicles(transit);
        // slackMax 给足 horizon，允许"早到等开门"这类等待被 slack 吸收
        routing.addDimension(transit, horizon, horizon, false, "Time");
        RoutingDimension time = routing.getMutableDimension("Time");

        // depot：到达时刻窗 [0, horizon]
        time.cumulVar(manager.nodeToIndex(0)).setRange(0, horizon);

        // 候选点：到达时刻下界 = 开门时刻，上界 = min(关门, 结束, 时长) - 停留时长
        for (int i = 1; i < n; i++) {
            PlannerPoi p = nodes.get(i);

            long openMin = p.openTime() == LocalTime.MIN || !p.openTime().isAfter(dayStart)
                    ? 0
                    : Math.max(0, java.time.Duration.between(dayStart, p.openTime()).toMinutes());

            long closeMin = p.closeTime() == LocalTime.MAX
                    ? Long.MAX_VALUE / 2
                    : java.time.Duration.between(dayStart, p.closeTime()).toMinutes();

            long arrivalMax = Math.min(closeMin, Math.min(dayEndMin, horizon)) - p.visitMinutes();
            if (arrivalMax < 0) {
                arrivalMax = 0;
            }

            long index = manager.nodeToIndex(i);
            time.cumulVar(index).setRange(openMin, arrivalMax);
            routing.addDisjunction(new long[]{index}, DROP_PENALTY);
        }

        // OR-Tools 9.11 会校验 local search neighborhood operators 的 use_relocate 等
        // 必须显式设 BOOL_TRUE/BOOL_FALSE，不能留 BOOL_UNSPECIFIED。直接用官方默认参数
        // 作底再覆盖我们关心的字段，避免手动枚举每个 operator 标志。
        RoutingSearchParameters params = com.google.ortools.constraintsolver.main
                .defaultRoutingSearchParameters().toBuilder()
                .setFirstSolutionStrategy(FirstSolutionStrategy.Value.PATH_CHEAPEST_ARC)
                .setLocalSearchMetaheuristic(LocalSearchMetaheuristic.Value.GUIDED_LOCAL_SEARCH)
                .setTimeLimit(com.google.protobuf.Duration.newBuilder()
                        .setSeconds(timeLimitSeconds).build())
                .build();

        Assignment solution = routing.solveWithParameters(params);
        if (solution == null) {
            return List.of();
        }

        List<PlannerPoi> order = new ArrayList<>();
        long index = routing.start(0);
        while (!routing.isEnd(index)) {
            int node = manager.indexToNode(index);
            if (node != 0) {
                order.add(nodes.get(node));
            }
            index = solution.value(routing.nextVar(index));
        }
        return order;
    }
}
