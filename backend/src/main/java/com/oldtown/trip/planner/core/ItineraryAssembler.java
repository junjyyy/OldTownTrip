package com.oldtown.trip.planner.core;

import com.oldtown.trip.planner.model.DailyPlan;
import com.oldtown.trip.planner.model.Itinerary;
import com.oldtown.trip.planner.model.PlanMetrics;
import com.oldtown.trip.planner.model.PlannerPoi;
import com.oldtown.trip.planner.model.Stop;
import com.oldtown.trip.planner.model.TripRequest;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 分层拼装器 —— 把三层串起来，产出完整行程。
 *
 * <p>分层结构（需求书核心设计）：
 * <pre>
 *   ① 酒店层：确定每日 Depot，<b>不参与 TSP</b>
 *   ② 景点层：在 Depot 约束下做 TSP-TW，得到每天的景点顺序
 *   ③ 餐厅层：沿时间轴在午/晚餐窗口就近插入餐厅
 * </pre>
 *
 * <p>为什么分层而不是一次性把所有点丢进 TSP：
 * <ul>
 *   <li>酒店一天只有一个，把它当 Depot 才符合现实；</li>
 *   <li>餐厅是"顺路"的附属点，混进 TSP 会为了吃饭绕远路；</li>
 *   <li>分层后每层都能单独测试与解释，答辩时"为什么这样排"才答得清楚。</li>
 * </ul>
 */
public final class ItineraryAssembler {

    /** 默认每天最多安排几个景点 */
    public static final int DEFAULT_MAX_STOPS_PER_DAY = 5;

    private final TravelMatrix matrix;
    private final TspTwSolver solver;
    private final MealPlanner mealPlanner;
    private final TimelineSimulator simulator;

    public ItineraryAssembler(TravelMatrix matrix, TspTwSolver.PreferenceWeights weights) {
        this.matrix = matrix;
        this.solver = new TspTwSolver(matrix, weights);
        this.mealPlanner = new MealPlanner(matrix);
        this.simulator = new TimelineSimulator(matrix);
    }

    /**
     * 生成完整行程。
     *
     * @param request     规划请求
     * @param hotel       每日 Depot
     * @param attractions 候选景点（全部）
     * @param restaurants 候选餐厅（全部）
     * @param weather     天气（可为 null，软约束）
     */
    public Itinerary assemble(TripRequest request,
                              PlannerPoi hotel,
                              List<PlannerPoi> attractions,
                              List<PlannerPoi> restaurants,
                              WeatherBrief weather) {

        long start = System.currentTimeMillis();

        List<PlannerPoi> pool = filterByPreference(attractions, request);
        List<DailyPlan> days = new ArrayList<>();
        Set<Long> used = new HashSet<>();

        int perDayStops = Math.min(DEFAULT_MAX_STOPS_PER_DAY,
                Math.max(1, (int) Math.ceil((double) pool.size() / request.days())));
        // 预算摊到每天每餐
        double perMealBudget = request.budgetYuan() > 0
                ? request.budgetYuan() / (request.days() * 3.0)
                : 0;

        for (int d = 1; d <= request.days(); d++) {
            List<PlannerPoi> candidates = pool.stream()
                    .filter(p -> !used.contains(p.id()))
                    .toList();

            // 每天用自己的起止时刻：第 2 天可能只玩半天，不能套用第 1 天的时段
            java.time.LocalTime dayStart = request.startOf(d);
            java.time.LocalTime dayEnd = request.endOf(d);
            int dayLimit = request.maxMinutesOf(d);

            List<PlannerPoi> route = solver.solve(hotel, candidates, perDayStops,
                    dayStart, dayEnd, dayLimit);

            List<PlannerPoi> withMeals = mealPlanner.insertMeals(hotel, route, restaurants,
                    dayStart, dayEnd, dayLimit, perMealBudget);

            DailyPlan plan = simulator.simulate(hotel, withMeals,
                    dayStart, dayEnd, dayLimit, d);

            // 给每一站补上"为什么排在这里"的说明
            plan = annotate(plan, request, weather);

            days.add(plan);
            withMeals.forEach(p -> used.add(p.id()));
        }

        long elapsed = System.currentTimeMillis() - start;
        boolean feasible = days.stream().allMatch(DailyPlan::feasible);

        List<String> suggestions = new ArrayList<>();
        double ticketTotal = days.stream().mapToDouble(DailyPlan::ticketTotal).sum();
        suggestions.addAll(ConstraintChecker.budgetSuggestions(ticketTotal, request.budgetYuan()));
        if (weather != null && !weather.isEmpty()) {
            // 逐天判断：只有真的下雨/高温的那天才提示，并明确说出"第几天、哪一天"
            for (DailyPlan day : days) {
                WeatherBrief.DayWeather w = weather.forDay(day.dayIndex());
                if (w == null) {
                    continue;
                }
                int outdoor = (int) day.stops().stream()
                        .filter(s -> s.poi().hasTag("室外"))
                        .count();
                suggestions.addAll(ConstraintChecker.weatherSuggestions(
                        day.dayIndex(), w.label(), w.rainMm(), w.maxTempC(), outdoor));
            }
            // 天气只覆盖了部分天数时明说，别让用户以为后面几天也查过了
            if (weather.coveredDays() < request.days()) {
                suggestions.add("天气只查到第 %d 天（预报范围有限），后面几天的降雨与气温未纳入判断。"
                        .formatted(weather.coveredDays()));
            }
        }
        if (!feasible) {
            suggestions.add("当前偏好组合下无法完全满足全部硬约束，已尽量保留可选景点。"
                    + "建议增加天数、放宽每日结束时刻，或减少必去景点。");
        }

        return new Itinerary(hotel, days, feasible, suggestions);
    }

    /** 生成评估指标（对比实验用）。 */
    public PlanMetrics measure(Itinerary itinerary, TripRequest request, long elapsedMs, int iterations) {
        double ticket = itinerary.totalTicket();
        double budgetDev = request.budgetYuan() > 0
                ? Math.abs(ticket - request.budgetYuan()) / request.budgetYuan()
                : 0;

        double score = preferenceScore(itinerary, request);

        return new PlanMetrics(elapsedMs, itinerary.feasible(),
                itinerary.totalTravelMinutes(), itinerary.totalStops(),
                ticket, budgetDev, score, iterations, 0);
    }

    /** 偏好满足度：有偏好标签时，命中景点占比；无偏好时按平均评分折算。 */
    public static double preferenceScore(Itinerary itinerary, TripRequest request) {
        List<PlannerPoi> pois = itinerary.days().stream()
                .flatMap(d -> d.stops().stream())
                .map(Stop::poi)
                .filter(p -> !p.hasTag(MealPlanner.TAG_MEAL))
                .toList();
        if (pois.isEmpty()) {
            return 0;
        }
        if (request.tags().isEmpty()) {
            return pois.stream().mapToDouble(PlannerPoi::rating).average().orElse(0) / 5.0;
        }
        long hit = pois.stream()
                .filter(p -> request.tags().stream().anyMatch(p::hasTag))
                .count();
        return (double) hit / pois.size();
    }

    /**
     * 按偏好排序候选景点：命中标签的优先，其次评分高的优先。
     *
     * <p>注意这里只做"排序"，不做"过滤"——保留全部景点交给 TSP，
     * 否则偏好一填就只剩 2 个景点可排了。
     */
    static List<PlannerPoi> filterByPreference(List<PlannerPoi> all, TripRequest request) {
        List<String> tags = request.tags();
        if (tags.isEmpty() && request.attractionTags().isEmpty()) {
            return new ArrayList<>(all);
        }
        List<String> effective = tags.isEmpty() ? request.attractionTags() : tags;

        List<PlannerPoi> out = new ArrayList<>(all);
        out.sort(Comparator
                .comparingInt((PlannerPoi p) -> hitCount(p, effective)).reversed()
                .thenComparing(Comparator.comparingDouble(PlannerPoi::rating).reversed()));
        return out;
    }

    private static int hitCount(PlannerPoi p, List<String> tags) {
        int c = 0;
        for (String t : tags) {
            if (p.hasTag(t)) {
                c++;
            }
        }
        return c;
    }

    /** 给每一站写"为什么这样排"（答辩必备）。 */
    private DailyPlan annotate(DailyPlan plan, TripRequest request, WeatherBrief weather) {
        List<Stop> newStops = new ArrayList<>();
        int index = 0;
        for (Stop s : plan.stops()) {
            String reason = buildReason(s, request, weather, index, plan.dayIndex());
            newStops.add(new Stop(s.poi(), s.arrive(), s.start(), s.leave(),
                    s.legFromPrev(), s.waitMinutes(), reason));
            index++;
        }
        return new DailyPlan(plan.dayIndex(), newStops, plan.totalMinutes(),
                plan.travelMinutes(), plan.ticketTotal(), plan.feasible(), plan.violations());
    }

    private String buildReason(Stop s, TripRequest request, WeatherBrief weather, int index,
                               int dayIndex) {
        List<String> parts = new ArrayList<>();

        if (index == 0) {
            parts.add("当天第一站，从酒店出发");
        } else {
            parts.add("从上一站过来约 %d 分钟（%s）"
                    .formatted(s.legFromPrev().minutes(), s.legFromPrev().mode().label()));
        }

        if (s.waitMinutes() >= 15) {
            parts.add("早到 %d 分钟，附近逛逛等开门".formatted(s.waitMinutes()));
        }

        if (s.poi().hasTag(MealPlanner.TAG_MEAL)) {
            parts.add("安排在饭点就近用餐，人均约 %.0f 元".formatted(s.poi().ticketPrice()));
        } else {
            List<String> hit = s.poi().tags().stream()
                    .filter(request.tags()::contains)
                    .toList();
            if (!hit.isEmpty()) {
                parts.add("命中偏好：" + String.join("、", hit));
            }
        }

        WeatherBrief.DayWeather today = weather == null ? null : weather.forDay(dayIndex);
        if (today != null && today.isRainy() && s.poi().hasTag("室外")) {
            parts.add("注意：第 %d 天（%s）有雨，此站为室外景点".formatted(dayIndex, today.label()));
        }

        if (s.poi().rating() >= 4.6) {
            parts.add("评分 %.1f，口碑较好".formatted(s.poi().rating()));
        }

        return String.join("；", parts) + "。";
    }

    /**
     * 天气摘要（软约束输入）。
     *
     * <p><b>为什么必须按天存</b>：两天行程里可能只有一天下雨。
     * 早先把多天平均成一个 {@code rainMm}，文案却写"当日预计降雨"，
     * 用户根本分不清是哪一天——两天的雨被抹成了一个不存在的"当日"。
     *
     * @param days 按日期排列的每日天气；拿不到天气时为空列表
     */
    public record WeatherBrief(List<DayWeather> days) {

        public WeatherBrief {
            days = days == null ? List.of() : List.copyOf(days);
        }

        /** 单天没有日期信息时的兼容构造（测试与兜底估算用）。 */
        public WeatherBrief(double rainMm, double maxTempC) {
            this(List.of(new DayWeather(null, null, rainMm, maxTempC)));
        }

        public static WeatherBrief empty() {
            return new WeatherBrief(List.of());
        }

        public boolean isEmpty() {
            return days.isEmpty();
        }

        /** 整个行程里最大的降雨量（用于"有没有雨"的粗判断）。 */
        public double rainMm() {
            return days.stream().mapToDouble(DayWeather::rainMm).max().orElse(0);
        }

        /** 整个行程里最高的气温。 */
        public double maxTempC() {
            return days.stream().mapToDouble(DayWeather::maxTempC).max().orElse(0);
        }

        public boolean isRainy() {
            return days.stream().anyMatch(DayWeather::isRainy);
        }

        public boolean isHot() {
            return days.stream().anyMatch(DayWeather::isHot);
        }

        /**
         * 取第 {@code dayIndex} 天（从 1 开始）的天气。
         *
         * <p><b>没有就返回 null，绝不拿别的天的天气顶替</b>。
         * 早先版本在列表不够长时回落成第一条，结果"第 2 天"的提示里写的是
         * 第 1 天的日期和雨量——这是编造数据，比没有提示更糟。
         * 天气是软约束，缺一天就少一条建议，行程照常能出。
         */
        public DayWeather forDay(int dayIndex) {
            int idx = dayIndex - 1;
            return idx >= 0 && idx < days.size() ? days.get(idx) : null;
        }

        /** 数据覆盖到第几天（用于前端说明"天气只到第 N 天"）。 */
        public int coveredDays() {
            return days.size();
        }

        /**
         * 某一天的天气。
         *
         * @param date     日期；未知时为 null
         * @param text     天气现象文字，如「小雨」；未知时为 null
         * @param rainMm   降水量（mm）
         * @param maxTempC 最高温（℃）
         */
        public record DayWeather(java.time.LocalDate date, String text, double rainMm, double maxTempC) {
            public boolean isRainy() {
                return rainMm >= 5;
            }

            public boolean isHot() {
                return maxTempC >= 33;
            }

            /** 「11-24 小雨」这样的短标签，用于文案。 */
            public String label() {
                StringBuilder sb = new StringBuilder();
                if (date != null) {
                    sb.append(date.getMonthValue()).append('-').append(date.getDayOfMonth());
                }
                if (text != null && !text.isBlank()) {
                    if (sb.length() > 0) {
                        sb.append(' ');
                    }
                    sb.append(text);
                }
                return sb.toString();
            }
        }
    }
}
