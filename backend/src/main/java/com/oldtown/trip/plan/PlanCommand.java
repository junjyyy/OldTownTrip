package com.oldtown.trip.plan;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * 规划命令 —— 从 HTTP 请求或实验脚本传进来的原始参数。
 *
 * <p>全部字段可空：用户可能只填"自然语言偏好"，也可能只点几个标签。
 * 具体怎么合并由 {@link PlanService} 决定。
 *
 * @param naturalLanguage 自然语言偏好，如"带爸妈两天，少走路，想看点老广州"
 * @param days            天数，null 表示从自然语言里推断
 * @param budget          总预算（元），null 表示从自然语言推断
 * @param companion       同行类型
 * @param tags            偏好标签
 * @param attractionTags  指定必去景点的标签（可选）
 * @param hotelId         酒店 id（数据库主键，Depot）
 * @param hotelName       自定义酒店名称（高德搜到的、不在库里的酒店）
 * @param hotelLng        自定义酒店经度
 * @param hotelLat        自定义酒店纬度
 * @param startDate       出发日期，null 默认明天
 * @param dailyStart      第 1 天（或统一）的出发时刻
 * @param dailyEnd        第 1 天（或统一）的结束时刻
 * @param dailyStartList  按天给出的出发时刻（前端逐天填写时用）
 * @param dailyEndList    按天给出的结束时刻
 * @param maxDailyMinutes 每日时长上限
 */
public record PlanCommand(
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

    public PlanCommand {
        tags = tags == null ? List.of() : List.copyOf(tags);
        attractionTags = attractionTags == null ? List.of() : List.copyOf(attractionTags);
        dailyStartList = dailyStartList == null ? List.of() : List.copyOf(dailyStartList);
        dailyEndList = dailyEndList == null ? List.of() : List.copyOf(dailyEndList);
    }

    /** 兼容旧签名（不区分每天）。 */
    public PlanCommand(String naturalLanguage, Integer days, Double budget, String companion,
                       List<String> tags, List<String> attractionTags, Long hotelId,
                       String hotelName, Double hotelLng, Double hotelLat, LocalDate startDate,
                       LocalTime dailyStart, LocalTime dailyEnd, Integer maxDailyMinutes) {
        this(naturalLanguage, days, budget, companion, tags, attractionTags, hotelId,
                hotelName, hotelLng, hotelLat, startDate, dailyStart, dailyEnd,
                null, null, maxDailyMinutes);
    }

    /** 最简构造：只用自然语言。 */
    public static PlanCommand ofText(String text) {
        return new PlanCommand(text, null, null, null, List.of(), List.of(), null,
                null, null, null, null, null, null, null, null, null);
    }

    /** 是否指定了"不在数据库里"的自定义酒店（高德搜到的）。 */
    public boolean hasCustomHotel() {
        return hotelLng != null && hotelLat != null
                && (hotelName != null || hotelId == null);
    }
}
