package com.oldtown.trip.planner.model;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * 一次规划请求（planner 的输入）。
 *
 * @param days          天数（1~2，需求书用例即一日游/两日游）
 * @param startDate     出发日期，仅用于天气查询与展示，不参与时间窗计算
 * @param dailyStart    第 1 天的出发时刻（{@link #startOf(int)} 取每天的）
 * @param dailyEnd      第 1 天的结束时刻
 * @param dailyStartList 每天的出发时刻，长度可能小于 days；为 null 时全部用 {@code dailyStart}
 * @param dailyEndList   每天的结束时刻，同上
 * @param maxDailyMinutes 每日总时长上限（分钟）的默认值，硬约束
 * @param budgetYuan    总预算（元），软约束
 * @param companion     同行类型：独自 / 情侣 / 亲子 / 长辈 / 朋友
 * @param tags          偏好标签，如 ["历史文化","美食"]
 * @param hotelId       酒店（每日 Depot），不参与 TSP
 * @param attractionTags 可选：只在这些标签内选景点
 */
public record TripRequest(
        int days,
        LocalDate startDate,
        LocalTime dailyStart,
        LocalTime dailyEnd,
        List<LocalTime> dailyStartList,
        List<LocalTime> dailyEndList,
        int maxDailyMinutes,
        double budgetYuan,
        String companion,
        List<String> tags,
        long hotelId,
        List<String> attractionTags
) {

    public TripRequest {
        if (days < MIN_DAYS || days > MAX_DAYS) {
            throw new IllegalArgumentException("天数只支持 " + MIN_DAYS + "~" + MAX_DAYS);
        }
        if (dailyStart == null || dailyEnd == null) {
            throw new IllegalArgumentException("每日起止时刻不能为空");
        }
        if (!dailyEnd.isAfter(dailyStart)) {
            throw new IllegalArgumentException("每日结束时刻必须晚于出发时刻");
        }
        if (maxDailyMinutes <= 0) {
            maxDailyMinutes = (int) java.time.Duration.between(dailyStart, dailyEnd).toMinutes();
        }
        tags = tags == null ? List.of() : List.copyOf(tags);
        attractionTags = attractionTags == null ? List.of() : List.copyOf(attractionTags);
        dailyStartList = dailyStartList == null ? List.of() : List.copyOf(dailyStartList);
        dailyEndList = dailyEndList == null ? List.of() : List.copyOf(dailyEndList);
        for (int i = 0; i < dailyStartList.size(); i++) {
            LocalTime sTemp = dailyStartList.get(i);
            if (sTemp == null) {
                throw new IllegalArgumentException("第 " + (i + 1) + " 天的出发时刻不能为空");
            }
        }
        for (int i = 0; i < dailyEndList.size(); i++) {
            LocalTime eTemp = dailyEndList.get(i);
            if (eTemp == null) {
                throw new IllegalArgumentException("第 " + (i + 1) + " 天的结束时刻不能为空");
            }
        }
    }

    /**
     * 兼容旧签名的构造器（不区分每天）。
     *
     * <p>测试与实验对照仍用它；按天不同的场景用带两个列表的那个。
     */
    public TripRequest(int days, LocalDate startDate, LocalTime dailyStart, LocalTime dailyEnd,
                       int maxDailyMinutes, double budgetYuan, String companion,
                       List<String> tags, long hotelId, List<String> attractionTags) {
        this(days, startDate, dailyStart, dailyEnd, null, null, maxDailyMinutes, budgetYuan,
                companion, tags, hotelId, attractionTags);
    }

    /**
     * 第 {@code dayIndex} 天的出发时刻（从 1 开始）。
     *
     * <p>列表里没给这一天就回落到统一的 {@code dailyStart}——
     * 前端只填了第 1 天时，后面几天沿用同一个时间，不会报错。
     */
    public LocalTime startOf(int dayIndex) {
        int idx = dayIndex - 1;
        return idx >= 0 && idx < dailyStartList.size() ? dailyStartList.get(idx) : dailyStart;
    }

    /** 第 {@code dayIndex} 天的结束时刻（从 1 开始）。 */
    public LocalTime endOf(int dayIndex) {
        int idx = dayIndex - 1;
        return idx >= 0 && idx < dailyEndList.size() ? dailyEndList.get(idx) : dailyEnd;
    }

    /**
     * 第 {@code dayIndex} 天的时长上限（分钟）。
     *
     * <p>没显式配 maxDailyMinutes 时，按那一天自己的起止时刻算，
     * 这样"第 2 天只玩半天"不会被第 1 天的长时段拖累。
     */
    public int maxMinutesOf(int dayIndex) {
        LocalTime sTemp = startOf(dayIndex);
        LocalTime eTemp = endOf(dayIndex);
        int span = (int) java.time.Duration.between(sTemp, eTemp).toMinutes();
        // maxDailyMinutes 是"全局上限"：两者取小，不能因为某天起止时段长就突破它
        return Math.min(maxDailyMinutes > 0 ? maxDailyMinutes : span, span);
    }

    /** 天数上限（需求书的用例只到两日游）。 */
    public static final int MAX_DAYS = 2;
    public static final int MIN_DAYS = 1;
}
