package com.oldtown.trip.infra.amap;

/**
 * 高德 POI（干净的领域对象）。
 *
 * <p>高德原始 JSON 里所有字段都是字符串，而且空值是 [] 而不是 null，
 * 所以这里先解析成 JsonNode 再手工映射，避免 Jackson 直接映射 String 时炸掉。
 *
 * @param id       POI 唯一 ID（如 B00140ABC1），缓存 key 和数据库 poi_id 都用它
 * @param name     名称
 * @param type     分类名，如「风景名胜;公园广场;公园」
 * @param typecode 分类码，高德 types 参数用它做精确过滤
 * @param address  地址
 * @param adname   区县名（越秀区 / 荔湾区）
 * @param tel      电话（常为空）
 * @param lng      经度，GCJ-02
 * @param lat      纬度，GCJ-02
 * @param rating   评分，来自 biz_ext.rating，需要 show_fields=business 才有；
 *                 景点常常给空数组（高德没有该 POI 的评分），此时为 null
 * @param cost     人均消费，来自 biz_ext.cost；酒店这项<b>永远是空</b>（酒店没有"人均消费"），
 *                 住宿看 {@link #star()}
 * @param star     星级（仅酒店有），来自 biz_ext.star，如 "5"；非酒店为 null。
 *                 这是酒店价位档的唯一可靠依据
 */
public record AmapPoi(
        String id,
        String name,
        String type,
        String typecode,
        String address,
        String adname,
        String tel,
        double lng,
        double lat,
        Double rating,
        Double cost,
        Integer star
) {
}
