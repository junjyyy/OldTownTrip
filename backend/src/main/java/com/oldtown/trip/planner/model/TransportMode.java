package com.oldtown.trip.planner.model;

/**
 * 一段行程内两点之间的交通方式。
 *
 * <p>注意 {@link #ESTIMATED}：当高德接口不可用、走 Haversine 直线距离兜底时使用，
 * 前端必须据此标注"交通时间为估算值"。
 */
public enum TransportMode {

    /** 步行 */
    WALK("步行"),

    /** 地铁 */
    METRO("地铁"),

    /** 打车 */
    TAXI("打车"),

    /** 兜底估算（直距 × 经验系数） */
    ESTIMATED("估算");

    private final String label;

    TransportMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
