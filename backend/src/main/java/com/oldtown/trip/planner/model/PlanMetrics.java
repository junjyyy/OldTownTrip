package com.oldtown.trip.planner.model;

/**
 * 求解过程的评估指标（答辩对比实验直接用它）。
 *
 * @param elapsedMs           求解耗时（毫秒）
 * @param feasible            是否找到可行解
 * @param totalTravelMinutes  总交通时间
 * @param totalStops          总景点数
 * @param ticketTotal         总门票 / 餐费
 * @param budgetDeviation     预算偏差 = |实际 - 预算| / 预算
 * @param preferenceScore     偏好满足度 0~1
 * @param iterations          2-opt 迭代次数
 * @param improvedFromConstructed 相比初始构造解，交通时间降低了多少（分钟）
 */
public record PlanMetrics(
        long elapsedMs,
        boolean feasible,
        int totalTravelMinutes,
        int totalStops,
        double ticketTotal,
        double budgetDeviation,
        double preferenceScore,
        int iterations,
        int improvedFromConstructed
) {

    public static PlanMetrics empty(long elapsedMs) {
        return new PlanMetrics(elapsedMs, false, 0, 0, 0, 0, 0, 0, 0);
    }
}
