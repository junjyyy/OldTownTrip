package com.oldtown.trip.planner.core;

import com.oldtown.trip.planner.model.DailyPlan;
import com.oldtown.trip.planner.model.Itinerary;
import com.oldtown.trip.planner.model.TripRequest;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 约束检查器：把"硬约束"和"软约束"明确分开。
 *
 * <p>这是需求书里的关键区分：
 * <ul>
 *   <li><b>硬约束</b>（违反 = 不可行，必须重排）：开放时间窗、地铁首末班车、
 *       每日总时长上限、必须在天黑前结束。</li>
 *   <li><b>软约束</b>（违反 = 只给建议，不阻断行程）：天气、预算。</li>
 * </ul>
 *
 * <p>把两者混在一起的系统，一旦下雨就排不出行程；分开之后才可能做到
 * "下雨了但我还是给你一条能走的线，只是提醒你带伞、把室外景点往后挪"。
 */
public final class ConstraintChecker {

    private ConstraintChecker() {
    }

    /**
     * 汇总硬约束违反项（从各天 DailyPlan 里收集）。
     *
     * @return 空列表 = 全部可行
     */
    public static List<String> hardViolations(Itinerary itinerary) {
        List<String> all = new ArrayList<>();
        for (DailyPlan day : itinerary.days()) {
            all.addAll(day.violations());
        }
        return all;
    }

    /**
     * 软约束：预算偏差建议。
     *
     * @param actual  实际花费（门票 + 餐饮 + 交通）
     * @param budget  预算
     */
    public static List<String> budgetSuggestions(double actual, double budget) {
        List<String> out = new ArrayList<>();
        if (budget <= 0) {
            return out;
        }
        double ratio = actual / budget;
        if (ratio > 1.15) {
            out.add("预计花费 %.0f 元，超出预算 %.0f 元（%.0f%%）。建议减少 1 个收费景点或选择人均更低的餐厅。"
                    .formatted(actual, actual - budget, (ratio - 1) * 100));
        } else if (ratio > 1.0) {
            out.add("预计花费 %.0f 元，略超预算 %.0f 元，属于可接受范围。"
                    .formatted(actual, actual - budget));
        }
        return out;
    }

    /**
     * 软约束：天气建议（只影响提示与排序倾向，不做硬过滤）。
     *
     * @param rainMm    当日降水量（mm），无数据传 0
     * @param maxTempC  当日最高气温（℃），无数据传 0
     * @param outdoorStops 当日室外景点数
     */
    /**
     * 天气建议。
     *
     * <p><b>必须带上"第几天、哪一天"</b>：早先的文案是"当日预计降雨 15.5mm"，
     * 但那个 15.5 是所有天数的平均值，两天行程里用户根本不知道说的是哪一天。
     * 现在每天单独判断、单独说明，不下雨的天就不出提示。
     *
     * @param dayIndex    第几天（从 1 开始）
     * @param dayLabel    日期标签，如「11-24 小雨」；为空时只说"第 N 天"
     * @param rainMm      该天降水量（mm）
     * @param maxTempC    该天最高温（℃）
     * @param outdoorStops 该天室外景点数
     */
    public static List<String> weatherSuggestions(int dayIndex, String dayLabel,
                                                  double rainMm, double maxTempC, int outdoorStops) {
        List<String> out = new ArrayList<>();
        String day = String.format("第 %d 天", dayIndex)
                + (dayLabel == null || dayLabel.isBlank() ? "" : "（" + dayLabel + "）");
        if (rainMm >= 5) {
            if (outdoorStops > 0) {
                out.add("%s预计降雨 %.1fmm，建议携带雨具；当天 %d 个室外景点，可优先安排室内场馆，或把室外景点挪到雨停时段。"
                        .formatted(day, rainMm, outdoorStops));
            } else {
                out.add("%s预计降雨 %.1fmm，建议携带雨具；当天景点多为室内，受降雨影响较小。"
                        .formatted(day, rainMm));
            }
        }
        if (maxTempC >= 33) {
            out.add("%s最高气温 %.0f℃，建议把室外景点安排在上午 10 点前或下午 4 点后，中午安排室内景点或用餐。"
                    .formatted(day, maxTempC));
        }
        return out;
    }

    /**
     * 校验一条具体的时间轴是否合法（供 2-opt 与外部复用）。
     */
    public static boolean isLegal(List<LocalTime> timeline, LocalTime dayStart, LocalTime dayEnd) {
        LocalTime prev = dayStart;
        for (LocalTime t : timeline) {
            if (t.isBefore(prev) || t.isAfter(dayEnd)) {
                return false;
            }
            prev = t;
        }
        return true;
    }

    /** 需求书口径：一天是否在天黑前结束（用每日结束时刻近似）。 */
    public static boolean endsBefore(TripRequest request, LocalTime actual) {
        return !actual.isAfter(request.dailyEnd());
    }
}
