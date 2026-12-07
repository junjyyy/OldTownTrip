package com.oldtown.trip.planner.model;

import java.time.LocalTime;
import java.util.List;

/**
 * 规划器眼中的"一个可访问点"（景点 / 餐厅 / 酒店都统一成它）。
 *
 * <p>这是 planner 包唯一的输入模型：<b>不含任何高德、Spring、数据库类型</b>。
 * 所有外部信息（POI id、坐标、营业时间、门票、偏好标签）在进入 planner 之前
 * 都已经被上层转换成本类型。这条约束保证了 planner 可以用纯 JUnit 跑，不依赖网络。
 *
 * @param id           业务主键（景点 id / 餐厅 id），不参与计算，只用于回写
 * @param name         名称
 * @param lng          经度，GCJ-02
 * @param lat          纬度，GCJ-02
 * @param openTime     开始营业时间
 * @param closeTime    结束营业时间（必须晚于 openTime）
 * @param visitMinutes 建议停留 / 用餐时长（分钟）
 * @param ticketPrice  门票或人均消费（元）
 * @param rating       评分，0~5，缺失填 0
 * @param tags         标签，用于偏好加权，如 ["历史文化","室内"]
 */
public record PlannerPoi(
        long id,
        String name,
        double lng,
        double lat,
        LocalTime openTime,
        LocalTime closeTime,
        int visitMinutes,
        double ticketPrice,
        double rating,
        List<String> tags
) {

    public PlannerPoi {
        if (openTime == null || closeTime == null) {
            throw new IllegalArgumentException("营业时间不能为空: " + name);
        }
        if (closeTime.isBefore(openTime)) {
            throw new IllegalArgumentException("结束营业时间早于开始时间: " + name);
        }
        // 酒店/Depot 的停留时长为 0；景点与餐厅必须为正
        if (visitMinutes < 0) {
            throw new IllegalArgumentException("停留时长不能为负: " + name);
        }
        tags = tags == null ? List.of() : List.copyOf(tags);
    }

    /**
     * 构造一个"酒店/Depot"：停留 0 分钟、票价 0。
     *
     * <p>酒店每天只在行程首尾出现，不参与 TSP 内部排序，
     * 因此单独提供工厂方法，避免上层重复写一堆 0。
     */
    public static PlannerPoi depot(long id, String name, double lng, double lat) {
        return new PlannerPoi(id, name, lng, lat,
                java.time.LocalTime.MIN, java.time.LocalTime.MAX, 0, 0, 0, List.of());
    }

    public boolean hasTag(String tag) {
        return tags.contains(tag);
    }

    /** 便于日志与断言的可读形式。 */
    @Override
    public String toString() {
        return "%s(%d)".formatted(name, id);
    }
}
