package com.oldtown.trip.planner.core;

import com.oldtown.trip.planner.model.Leg;
import com.oldtown.trip.planner.model.PlannerPoi;

import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * TSP-TW 求解器：最近邻构造 + 2-opt 改进，每一步都做时间窗可行性校验。
 *
 * <p>为什么自己写而不是用 OR-Tools：
 * <ul>
 *   <li>OR-Tools 的 CP-SAT 依赖 native 库，答辩机器上装不起来是真实风险；</li>
 *   <li>本题规模小（单日 5~8 个景点），2-opt 已经足够，且完全可解释；</li>
 *   <li>自己写才能演示"每一步都在校验时间窗"这个核心思路。</li>
 * </ul>
 *
 * <p>算法分两段：
 * <ol>
 *   <li><b>构造</b>：最近邻 —— 从酒店出发，每次选"能排进去且综合代价最小"的下一站。
 *       综合代价 = 交通时间 + 0.5 × 等待时间，并扣减偏好与评分奖励。</li>
 *   <li><b>改进</b>：2-opt —— 反转一段子路径，若目标函数下降<b>且</b>时间轴仍然可行才接受。
 *       这是"多约束"的体现：几何上更短的路，可能因为把某个景点推过了关门时间而不可行。</li>
 * </ol>
 *
 * <p>本类无状态、零依赖、无 I/O，纯 JUnit 可测。
 */
public final class TspTwSolver {

    private final TravelMatrix matrix;
    private final TimelineSimulator simulator;
    private final PreferenceWeights weights;

    public TspTwSolver(TravelMatrix matrix, PreferenceWeights weights) {
        this.matrix = matrix;
        this.simulator = new TimelineSimulator(matrix);
        this.weights = weights == null ? PreferenceWeights.NEUTRAL : weights;
    }

    /**
     * 求解一天的访问顺序。
     *
     * @param depot     起点（酒店）
     * @param candidates 候选景点（已按偏好预筛过）
     * @param maxStops  每天最多安排几个
     * @param dayStart  出发时刻
     * @param dayEnd    必须结束时刻
     * @param maxDailyMinutes 每日时长上限
     * @return 可行顺序；若一个都排不进去返回空列表
     */
    public List<PlannerPoi> solve(PlannerPoi depot,
                                  List<PlannerPoi> candidates,
                                  int maxStops,
                                  LocalTime dayStart,
                                  LocalTime dayEnd,
                                  int maxDailyMinutes) {

        List<PlannerPoi> constructed = construct(depot, candidates, maxStops,
                dayStart, dayEnd, maxDailyMinutes);
        if (constructed.size() < 2) {
            return constructed;
        }
        return improve(depot, constructed, dayStart, dayEnd, maxDailyMinutes);
    }

    /** 第一阶段：带时间窗校验的最近邻构造。 */
    List<PlannerPoi> construct(PlannerPoi depot,
                               List<PlannerPoi> candidates,
                               int maxStops,
                               LocalTime dayStart,
                               LocalTime dayEnd,
                               int maxDailyMinutes) {

        List<PlannerPoi> remaining = new ArrayList<>(candidates);
        List<PlannerPoi> sequence = new ArrayList<>();

        PlannerPoi prev = depot;
        LocalTime cursor = dayStart;

        while (sequence.size() < maxStops && !remaining.isEmpty()) {
            PlannerPoi best = null;
            double bestScore = Double.MAX_VALUE;
            LocalTime bestLeave = null;

            for (PlannerPoi cand : remaining) {
                Leg leg = matrix.between(prev, cand);
                LocalTime arrive = cursor.plusMinutes(leg.minutes());

                // 硬约束：地铁末班车
                if (leg.isMetro() && leg.lastDeparture() != null && cursor.isAfter(leg.lastDeparture())) {
                    continue;
                }

                LocalTime start = arrive.isBefore(cand.openTime()) ? cand.openTime() : arrive;
                LocalTime leave = start.plusMinutes(cand.visitMinutes());

                // 硬约束：开放时间窗 / 每日结束时刻 / 每日时长上限
                if (leave.isAfter(cand.closeTime()) || leave.isAfter(dayEnd)) {
                    continue;
                }
                if (Duration.between(dayStart, leave).toMinutes() > maxDailyMinutes) {
                    continue;
                }

                int wait = (int) Duration.between(arrive, start).toMinutes();
                double score = leg.minutes() + wait * 0.5
                        - weights.reward(cand) - cand.rating() * 2.0;

                if (score < bestScore) {
                    bestScore = score;
                    best = cand;
                    bestLeave = leave;
                }
            }

            if (best == null) {
                break;
            }

            sequence.add(best);
            remaining.remove(best);
            prev = best;
            cursor = bestLeave;
        }

        return sequence;
    }

    /** 第二阶段：2-opt 改进，每次交换都要求时间轴仍可行。 */
    List<PlannerPoi> improve(PlannerPoi depot,
                             List<PlannerPoi> init,
                             LocalTime dayStart,
                             LocalTime dayEnd,
                             int maxDailyMinutes) {

        List<PlannerPoi> best = new ArrayList<>(init);
        double bestCost = simulator.objective(depot, best, dayStart, dayEnd, maxDailyMinutes);
        boolean improved = true;
        int guard = 0;

        while (improved && guard++ < 100) {
            improved = false;
            for (int i = 0; i < best.size() - 1; i++) {
                for (int j = i + 1; j < best.size(); j++) {
                    List<PlannerPoi> candidate = twoOptSwap(best, i, j);

                    // 关键：先跑时间轴模拟，不可行直接跳过（需求书原话）
                    if (!simulator.isFeasible(depot, candidate, dayStart, dayEnd, maxDailyMinutes)) {
                        continue;
                    }
                    double cost = simulator.objective(depot, candidate, dayStart, dayEnd, maxDailyMinutes);
                    if (cost < bestCost - 1e-6) {
                        best = candidate;
                        bestCost = cost;
                        improved = true;
                    }
                }
            }
        }
        return best;
    }

    /** 反转 [i, j] 区间的子路径 —— 标准 2-opt 邻域。 */
    static <T> List<T> twoOptSwap(List<T> list, int i, int j) {
        List<T> out = new ArrayList<>(list);
        while (i < j) {
            T tmp = out.get(i);
            out.set(i, out.get(j));
            out.set(j, tmp);
            i++;
            j--;
        }
        return out;
    }

    public TimelineSimulator simulator() {
        return simulator;
    }

    /**
     * 偏好权重：不同偏好标签给不同奖励值（分钟当量），
     * 让"历史文化"偏好下博物馆类景点在同等距离时优先。
     */
    public static final class PreferenceWeights {

        public static final PreferenceWeights NEUTRAL = new PreferenceWeights(Set.of(), 0);

        private final Set<String> preferredTags;
        private final double bonusMinutes;

        public PreferenceWeights(Set<String> preferredTags, double bonusMinutes) {
            this.preferredTags = preferredTags == null ? Set.of() : Set.copyOf(preferredTags);
            this.bonusMinutes = bonusMinutes;
        }

        /** 命中偏好标签时返回奖励分钟数。 */
        public double reward(PlannerPoi poi) {
            if (preferredTags.isEmpty()) {
                return 0;
            }
            for (String tag : poi.tags()) {
                if (preferredTags.contains(tag)) {
                    return bonusMinutes;
                }
            }
            return 0;
        }
    }
}
