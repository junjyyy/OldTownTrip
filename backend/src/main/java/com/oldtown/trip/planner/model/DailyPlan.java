package com.oldtown.trip.planner.model;

import java.time.LocalTime;
import java.util.List;

/**
 * 一天的行程。
 *
 * @param dayIndex   第几天，从 1 开始
 * @param stops      按时间顺序的站点
 * @param totalMinutes 从出发到最后一站离开的总时长
 * @param travelMinutes 交通总耗时
 * @param ticketTotal  门票 / 餐费合计
 * @param feasible   是否满足全部硬约束
 * @param violations 违反的硬约束说明（feasible=false 时非空）
 */
public record DailyPlan(
        int dayIndex,
        List<Stop> stops,
        int totalMinutes,
        int travelMinutes,
        double ticketTotal,
        boolean feasible,
        List<String> violations
) {

    public DailyPlan {
        stops = stops == null ? List.of() : List.copyOf(stops);
        violations = violations == null ? List.of() : List.copyOf(violations);
    }

    public LocalTime lastLeave() {
        return stops.isEmpty() ? null : stops.get(stops.size() - 1).leave();
    }
}
