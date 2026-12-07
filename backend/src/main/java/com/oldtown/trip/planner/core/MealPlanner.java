package com.oldtown.trip.planner.core;

import com.oldtown.trip.planner.model.Leg;
import com.oldtown.trip.planner.model.PlannerPoi;

import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 餐厅层：在午/晚餐窗口内"顺路"插入餐厅。
 *
 * <p>为什么餐厅不进 TSP：餐厅是<b>依附于景点</b>的——你不会为了吃一顿饭
 * 从越秀跑到荔湾再跑回来。所以策略是"景点顺序定好之后，跟着时间轴走，
 * 走到饭点时在当前所在位置附近塞一家还开着、还合预算的餐厅"。
 *
 * <p>实现要点：本类自己维护一个"当前在哪个点、当前几点"的游标，
 * 每插入一个点（景点或餐厅）都更新它；任何一次插入若导致后续硬约束失败，
 * 就不插。这样保证插完餐厅的整体时间轴仍然可行。
 */
public final class MealPlanner {

    /** 午餐窗口 */
    public static final LocalTime LUNCH_START = LocalTime.of(11, 0);
    public static final LocalTime LUNCH_END = LocalTime.of(13, 30);

    /** 晚餐窗口 */
    public static final LocalTime DINNER_START = LocalTime.of(17, 0);
    public static final LocalTime DINNER_END = LocalTime.of(19, 30);

    /** 餐厅标签，用于区分"这是吃饭不是游览" */
    public static final String TAG_MEAL = "用餐";

    private final TravelMatrix matrix;

    public MealPlanner(TravelMatrix matrix) {
        this.matrix = matrix;
    }

    /**
     * 在一天的景点顺序里插入餐厅，返回混排后的完整序列。
     *
     * @param depot           当日起点（酒店）
     * @param attractions     已由 TSP 排好的景点顺序
     * @param restaurants     候选餐厅池
     * @param dayStart        出发时刻
     * @param dayEnd          必须结束时刻
     * @param maxDailyMinutes 每日时长上限
     * @param perMealBudget   单餐人均预算（元），&lt;=0 表示不限
     * @return 景点与餐厅混排后的序列（餐厅带 {@link #TAG_MEAL} 标签）
     */
    public List<PlannerPoi> insertMeals(PlannerPoi depot,
                                        List<PlannerPoi> attractions,
                                        List<PlannerPoi> restaurants,
                                        LocalTime dayStart,
                                        LocalTime dayEnd,
                                        int maxDailyMinutes,
                                        double perMealBudget) {

        List<PlannerPoi> out = new ArrayList<>();
        List<PlannerPoi> pool = new ArrayList<>(restaurants);

        PlannerPoi prev = depot;
        LocalTime cursor = dayStart;
        boolean lunchDone = false;
        boolean dinnerDone = false;

        for (PlannerPoi next : attractions) {

            // --- 先看当前时刻是否落进饭点，是则插餐厅 ---
            if (!lunchDone && inWindow(cursor, LUNCH_START, LUNCH_END)) {
                Slot slot = pickRestaurant(pool, prev, cursor, out, dayStart, dayEnd,
                        maxDailyMinutes, perMealBudget);
                if (slot != null) {
                    out.add(slot.poi());
                    prev = slot.poi();
                    cursor = slot.leave();
                    lunchDone = true;
                }
            }
            if (!dinnerDone && inWindow(cursor, DINNER_START, DINNER_END)) {
                Slot slot = pickRestaurant(pool, prev, cursor, out, dayStart, dayEnd,
                        maxDailyMinutes, perMealBudget);
                if (slot != null) {
                    out.add(slot.poi());
                    prev = slot.poi();
                    cursor = slot.leave();
                    dinnerDone = true;
                }
            }

            // --- 再排这个景点 ---
            Leg leg = matrix.between(prev, next);
            LocalTime arrive = cursor.plusMinutes(leg.minutes());
            LocalTime start = arrive.isBefore(next.openTime()) ? next.openTime() : arrive;
            LocalTime leave = start.plusMinutes(next.visitMinutes());

            if (!fits(next, leave, dayStart, dayEnd, maxDailyMinutes)) {
                // 排不进去就跳过这个景点（TSP 阶段已保证单独可行，插餐厅才可能挤掉）
                continue;
            }

            out.add(next);
            prev = next;
            cursor = leave;
        }

        // --- 收尾：如果一天结束时还没吃晚饭且时间还早，补一顿 ---
        if (!dinnerDone && inWindow(cursor, DINNER_START, DINNER_END)) {
            Slot slot = pickRestaurant(pool, prev, cursor, out, dayStart, dayEnd,
                    maxDailyMinutes, perMealBudget);
            if (slot != null) {
                out.add(slot.poi());
            }
        }

        return out;
    }

    /** 一个待插入的餐厅槽位。 */
    private record Slot(PlannerPoi poi, LocalTime leave) {
    }

    /**
     * 从餐厅池里挑一家"最近且合法"的，挑中即从池中移除。
     *
     * @return null 表示没有可用的
     */
    private Slot pickRestaurant(List<PlannerPoi> pool,
                                PlannerPoi prev,
                                LocalTime cursor,
                                List<PlannerPoi> already,
                                LocalTime dayStart,
                                LocalTime dayEnd,
                                int maxDailyMinutes,
                                double perMealBudget) {

        PlannerPoi best = null;
        LocalTime bestLeave = null;
        int bestTravel = Integer.MAX_VALUE;

        for (PlannerPoi r : pool) {
            if (already.stream().anyMatch(p -> p.id() == r.id())) {
                continue; // 一天不重复同一家
            }
            // 人均明显超预算（1.5 倍）的不考虑
            if (perMealBudget > 0 && r.ticketPrice() > perMealBudget * 1.5) {
                continue;
            }
            Leg leg = matrix.between(prev, r);
            LocalTime arrive = cursor.plusMinutes(leg.minutes());
            LocalTime start = arrive.isBefore(r.openTime()) ? r.openTime() : arrive;
            LocalTime leave = start.plusMinutes(r.visitMinutes());

            if (!fits(r, leave, dayStart, dayEnd, maxDailyMinutes)) {
                continue;
            }
            if (leg.minutes() < bestTravel) {
                bestTravel = leg.minutes();
                best = r;
                bestLeave = leave;
            }
        }

        if (best == null) {
            return null;
        }
        pool.remove(best);
        return new Slot(best, bestLeave);
    }

    /** 统一的硬约束判定：关门、结束时刻、每日时长。 */
    private boolean fits(PlannerPoi poi, LocalTime leave,
                         LocalTime dayStart, LocalTime dayEnd, int maxDailyMinutes) {
        return !leave.isAfter(poi.closeTime())
                && !leave.isAfter(dayEnd)
                && Duration.between(dayStart, leave).toMinutes() <= maxDailyMinutes;
    }

    private boolean inWindow(LocalTime t, LocalTime from, LocalTime to) {
        return !t.isBefore(from) && !t.isAfter(to);
    }
}
