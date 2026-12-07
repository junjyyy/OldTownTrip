package com.oldtown.trip.planner.core;

import com.oldtown.trip.planner.model.DailyPlan;
import com.oldtown.trip.planner.model.Leg;
import com.oldtown.trip.planner.model.PlannerPoi;
import com.oldtown.trip.planner.model.Stop;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 时间轴推演器 —— 本项目最核心的一段逻辑。
 *
 * <p>给定"出发时刻 + 按顺序排列的景点序列"，逐步模拟真实的一天：
 * <pre>
 *   arrive = prev.leave + transit(prev, cur)
 *   若该段是地铁且 arrive 已过末班车 → 不可行
 *   start  = max(arrive, cur.openTime)          // 早到要等开门
 *   若 start + visitMinutes > cur.closeTime → 不可行   // 逛不完
 *   leave  = start + visitMinutes
 *   若 leave - dayStart > maxDailyMinutes → 不可行      // 超出每日时长上限
 * </pre>
 *
 * <p>2-opt 每次尝试交换两站，都要先用它跑一遍；不可行就撤销这次交换。
 * 这就是需求书里"每次交换后按时间轴模拟做可行性校验，不可行撤销"的实现。
 *
 * <p>本类无状态、无依赖、无 I/O —— 单元测试可以穷举各种边界。
 */
public final class TimelineSimulator {

    private final TravelMatrix matrix;

    public TimelineSimulator(TravelMatrix matrix) {
        this.matrix = matrix;
    }

    /**
     * 推演一天的行程。
     *
     * @param depot         当天的起点/终点（酒店）
     * @param sequence      按顺序要去的景点
     * @param dayStartDate  当天出发时刻
     * @param dailyEnd      必须结束的时刻
     * @param maxDailyMinutes 每日总时长上限
     * @param dayIndex      第几天（写进结果）
     */
    public DailyPlan simulate(PlannerPoi depot,
                              List<PlannerPoi> sequence,
                              LocalTime dayStartDate,
                              LocalTime dailyEnd,
                              int maxDailyMinutes,
                              int dayIndex) {

        List<Stop> stops = new ArrayList<>();
        List<String> violations = new ArrayList<>();

        PlannerPoi prev = depot;
        LocalTime cursor = dayStartDate;
        int travelMinutes = 0;
        double ticketTotal = 0;
        boolean feasible = true;

        for (int i = 0; i < sequence.size(); i++) {
            PlannerPoi cur = sequence.get(i);
            Leg leg = matrix.between(prev, cur);
            travelMinutes += leg.minutes();

            LocalTime arrive = cursor.plusMinutes(leg.minutes());

            // ---- 硬约束 1：地铁末班车 ----
            if (leg.isMetro() && leg.lastDeparture() != null
                    && cursor.isAfter(leg.lastDeparture())) {
                feasible = false;
                violations.add("%s → %s 赶不上地铁末班车（末班 %s，当前 %s）"
                        .formatted(prev.name(), cur.name(), leg.lastDeparture(), cursor));
            }

            // ---- 硬约束 2：开放时间窗 ----
            int waitMinutes = 0;
            LocalTime start;
            if (arrive.isBefore(cur.openTime())) {
                waitMinutes = (int) java.time.Duration.between(arrive, cur.openTime()).toMinutes();
                start = cur.openTime();
            } else {
                start = arrive;
            }

            LocalTime leave = start.plusMinutes(cur.visitMinutes());
            if (leave.isAfter(cur.closeTime())) {
                feasible = false;
                violations.add("%s 逛不完：%s 开始，需 %d 分钟，但 %s 关门"
                        .formatted(cur.name(), start, cur.visitMinutes(), cur.closeTime()));
            }

            // ---- 硬约束 3：每日总时长 ----
            int elapsed = (int) java.time.Duration.between(dayStartDate, leave).toMinutes();
            if (elapsed > maxDailyMinutes) {
                feasible = false;
                violations.add("第 %d 天超出每日时长上限：已用 %d 分钟，上限 %d 分钟"
                        .formatted(dayIndex, elapsed, maxDailyMinutes));
            }

            // ---- 硬约束 4：必须在天黑/关门前结束 ----
            if (leave.isAfter(dailyEnd)) {
                feasible = false;
                violations.add("%s 结束后已到 %s，超过每日结束时刻 %s"
                        .formatted(cur.name(), leave, dailyEnd));
            }

            ticketTotal += cur.ticketPrice();
            stops.add(new Stop(cur, arrive, start, leave, leg, waitMinutes, ""));
            prev = cur;
            cursor = leave;
        }

        int totalMinutes = stops.isEmpty() ? 0
                : (int) java.time.Duration.between(dayStartDate, cursor).toMinutes();

        return new DailyPlan(dayIndex, stops, totalMinutes, travelMinutes,
                ticketTotal, feasible, violations);
    }

    /** 便捷方法：只判断可行性，2-opt 内循环用，避免构造完整 DailyPlan 的开销。 */
    public boolean isFeasible(PlannerPoi depot,
                              List<PlannerPoi> sequence,
                              LocalTime dayStartDate,
                              LocalTime dailyEnd,
                              int maxDailyMinutes) {
        PlannerPoi prev = depot;
        LocalTime cursor = dayStartDate;

        for (PlannerPoi cur : sequence) {
            Leg leg = matrix.between(prev, cur);
            LocalTime arrive = cursor.plusMinutes(leg.minutes());

            if (leg.isMetro() && leg.lastDeparture() != null
                    && cursor.isAfter(leg.lastDeparture())) {
                return false;
            }

            LocalTime start = arrive.isBefore(cur.openTime()) ? cur.openTime() : arrive;
            LocalTime leave = start.plusMinutes(cur.visitMinutes());

            if (leave.isAfter(cur.closeTime()) || leave.isAfter(dailyEnd)) {
                return false;
            }
            if (java.time.Duration.between(dayStartDate, leave).toMinutes() > maxDailyMinutes) {
                return false;
            }
            prev = cur;
            cursor = leave;
        }
        return true;
    }

    /**
     * 计算一天的"目标函数值"：总交通时间为主，等待时间为辅。
     *
     * <p>2-opt 用这个比较两个候选解谁更好。加等待时间是为了避免
     * "为了少走路而早早到达等一小时"这种看起来交通最短、实际体验差的解。
     */
    public double objective(PlannerPoi depot,
                            List<PlannerPoi> sequence,
                            LocalTime dayStartDate,
                            LocalTime dailyEnd,
                            int maxDailyMinutes) {
        PlannerPoi prev = depot;
        LocalTime cursor = dayStartDate;
        double cost = 0;

        for (PlannerPoi cur : sequence) {
            Leg leg = matrix.between(prev, cur);
            LocalTime arrive = cursor.plusMinutes(leg.minutes());
            LocalTime start = arrive.isBefore(cur.openTime()) ? cur.openTime() : arrive;
            int wait = (int) java.time.Duration.between(arrive, start).toMinutes();

            // 等待按 0.5 权重计入，交通按 1.0
            cost += leg.minutes() + wait * 0.5;

            cursor = start.plusMinutes(cur.visitMinutes());
            prev = cur;
        }
        return cost;
    }
}
