package com.oldtown.trip.api.dto;

/**
 * 酒店下拉项。
 *
 * <p>两种来源混在一起返回，用 {@code source} 区分：
 * <ul>
 *   <li>{@code db} —— 数据库里预置的演示酒店，{@code hotelId} 是数据库主键，可直接提交；</li>
 *   <li>{@code amap} —— 高德实时搜索到的酒店，{@code hotelId} 为 null，
 *       改为提交 {@code lng}/{@code lat}/{@code name} 三个字段。</li>
 * </ul>
 *
 * <p>为什么不用同一个 id 空间：数据库主键只有预置的几条，高德返回的是字符串 POI id
 * （如 {@code B00190GD2H}），两者无法统一。前端按 {@code source} 决定提交哪种参数，
 * 后端 {@code PlanService} 也按字段有无来分流，比硬造一套映射更直白。
 */
public record HotelOption(
        Long hotelId,
        String name,
        double lng,
        double lat,
        Integer priceLevel,
        String tags,
        String source
) {

    public static HotelOption ofDb(Long id, String name, double lng, double lat,
                                  Integer priceLevel, String tags) {
        return new HotelOption(id, name, lng, lat, priceLevel, tags, "db");
    }

    public static HotelOption ofAmap(String name, double lng, double lat,
                                     Integer priceLevel, String tags) {
        return new HotelOption(null, name, lng, lat, priceLevel, tags, "amap");
    }
}
