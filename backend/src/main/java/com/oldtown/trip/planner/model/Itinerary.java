package com.oldtown.trip.planner.model;

import java.util.List;

/**
 * 完整行程（planner 的输出）。
 *
 * @param hotel      每日 Depot
 * @param days       每日行程
 * @param feasible   全部天数是否都可行
 * @param suggestions 软约束建议（天气、预算），不阻断行程
 */
public record Itinerary(
        PlannerPoi hotel,
        List<DailyPlan> days,
        boolean feasible,
        List<String> suggestions
) {

    public Itinerary {
        days = days == null ? List.of() : List.copyOf(days);
        suggestions = suggestions == null ? List.of() : List.copyOf(suggestions);
    }

    public int totalStops() {
        return days.stream().mapToInt(d -> d.stops().size()).sum();
    }

    public double totalTicket() {
        return days.stream().mapToDouble(DailyPlan::ticketTotal).sum();
    }

    public int totalTravelMinutes() {
        return days.stream().mapToInt(DailyPlan::travelMinutes).sum();
    }
}
