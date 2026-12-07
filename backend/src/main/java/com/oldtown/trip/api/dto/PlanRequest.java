package com.oldtown.trip.api.dto;

import com.oldtown.trip.plan.PlanCommand;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * 规划请求体（前端 POST /api/plan 用）。
 *
 * <p>字段全部可选：只传 {@code naturalLanguage} 也能出结果。
 *
 * <p>酒店两种传法，二选一：
 * <ul>
 *   <li>数据库预置：只传 {@code hotelId}；</li>
 *   <li>高德搜到的：传 {@code hotelName} + {@code hotelLng} + {@code hotelLat}。</li>
 * </ul>
 *
 * <p><b>每天的起止时刻</b>：优先用 {@code dailyStartList}/{@code dailyEndList}（下标 0 = 第 1 天），
 * 没给就回落到 {@code dailyStart}/{@code dailyEnd}。两天行程很常见“第 1 天全天、第 2 天只玩半天”。
 */
public record PlanRequest(
        String naturalLanguage,
        Integer days,
        Double budget,
        String companion,
        List<String> tags,
        List<String> attractionTags,
        Long hotelId,
        String hotelName,
        Double hotelLng,
        Double hotelLat,
        LocalDate startDate,
        LocalTime dailyStart,
        LocalTime dailyEnd,
        List<LocalTime> dailyStartList,
        List<LocalTime> dailyEndList,
        Integer maxDailyMinutes
) {

    public PlanCommand toCommand() {
        return new PlanCommand(naturalLanguage, days, budget, companion, tags, attractionTags,
                hotelId, hotelName, hotelLng, hotelLat,
                startDate, dailyStart, dailyEnd,
                dailyStartList, dailyEndList, maxDailyMinutes);
    }
}
