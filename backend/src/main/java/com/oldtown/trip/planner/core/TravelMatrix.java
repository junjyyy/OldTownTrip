package com.oldtown.trip.planner.core;

import com.oldtown.trip.planner.model.Leg;
import com.oldtown.trip.planner.model.PlannerPoi;

/**
 * 两点之间交通信息的供给者。
 *
 * <p>这是一个<b>函数式接口</b>，由上层（infra 层）注入实现：
 * 生产环境是"高德路径规划 + 两级缓存"，测试环境是"直线距离矩阵"。
 * planner 只认这个接口，因此可以完全离线单测。
 */
@FunctionalInterface
public interface TravelMatrix {

    /**
     * 求从 from 到 to 的一段交通。
     *
     * @return 永不为 null；无法获取时返回 estimated=true 的兜底值
     */
    Leg between(PlannerPoi from, PlannerPoi to);

    /**
     * 基于直线的兜底实现：Haversine 距离 × 经验系数。
     *
     * <p>步行速度 4.5 km/h（1.25 m/s），地铁按 1.2 倍直线折算并假设含进出站步行，
     * 系数按需求书：步行 ×1.3、地铁 ×1.2。
     */
    static TravelMatrix haversine() {
        return (from, to) -> {
            double straight = haversineMeters(from.lat(), from.lng(), to.lat(), to.lng());
            if (straight <= 0) {
                return Leg.estimated(1, 0, com.oldtown.trip.planner.model.TransportMode.ESTIMATED);
            }
            // 需求书：步行 ×1.3，地铁 ×1.2（直线距离折成实际路程）
            int walkMeters = (int) Math.round(straight * 1.3);
            int walkMinutes = Math.max(1, (int) Math.round(walkMeters / 75.0)); // 75 m/min ≈ 4.5km/h

            if (straight <= 1200) {
                // 1.2km 以内一律步行
                return Leg.estimated(walkMinutes, walkMeters,
                        com.oldtown.trip.planner.model.TransportMode.WALK);
            }
            int metroMeters = (int) Math.round(straight * 1.2);
            // 地铁：平均旅速约 35km/h，再加 8 分钟进出站与候车
            int metroMinutes = Math.max(1, (int) Math.round(metroMeters / 583.0) + 8);
            if (metroMinutes < walkMinutes) {
                return Leg.estimated(metroMinutes, metroMeters,
                        com.oldtown.trip.planner.model.TransportMode.METRO);
            }
            return Leg.estimated(walkMinutes, walkMeters,
                    com.oldtown.trip.planner.model.TransportMode.WALK);
        };
    }

    /** Haversine 直线距离（米）。 */
    static double haversineMeters(double lat1, double lng1, double lat2, double lng2) {
        final double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }
}
