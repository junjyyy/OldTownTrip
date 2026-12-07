package com.oldtown.trip.planner.model;

import java.time.LocalTime;
import java.util.List;

/**
 * 两点之间的一段交通。
 *
 * @param minutes        预计耗时（分钟），向上取整
 * @param meters         距离（米）
 * @param mode           交通方式
 * @param fareYuan       该段费用（地铁票价 / 打车估价 / 步行 0）
 * @param lastDeparture  若为地铁，该段最晚可出发时刻（本地时间）；非地铁为 null。
 *                       时间轴推演时用它做"末班车"硬约束校验。
 * @param estimated      true 表示这是兜底估算值，前端需标注
 * @param transfer       换乘方案（仅地铁有；步行/打车为 null）。让用户知道"坐哪号线、在哪换"
 * @param entryExit      上车站 / 下车站的**推荐出口**（仅地铁有）。最优出口按"离目的地步行最近"选
 */
public record Leg(
        int minutes,
        int meters,
        TransportMode mode,
        double fareYuan,
        LocalTime lastDeparture,
        boolean estimated,
        List<Ride> transfer,
        StationExit entryExit
) {

    public static Leg walk(int minutes, int meters) {
        return new Leg(Math.max(minutes, 1), meters, TransportMode.WALK, 0, null, false,
                List.of(), null);
    }

    public static Leg metro(int minutes, int meters, double fare, LocalTime lastDeparture) {
        return new Leg(Math.max(minutes, 1), meters, TransportMode.METRO, fare, lastDeparture, false,
                List.of(), null);
    }

    public static Leg estimated(int minutes, int meters, TransportMode mode) {
        return new Leg(Math.max(minutes, 1), meters, mode, 0, null, true,
                List.of(), null);
    }

    /**
     * 给地铁段补上"坐哪一路、在哪换乘、从哪个口进出"。
     *
     * <p>时间轴推演只用 minutes / lastDeparture，这里补的信息纯属**展示层**，
     * 所以放在 Leg 的末尾、用不可变替换的方式附加，不影响任何约束计算。
     */
    public Leg withRide(List<Ride> rides, StationExit exits) {
        return new Leg(minutes, meters, mode, fareYuan, lastDeparture, estimated,
                rides == null ? List.of() : List.copyOf(rides), exits);
    }

    public boolean isMetro() {
        return mode == TransportMode.METRO;
    }

    /** 是否带着可展示的地铁换乘方案。 */
    public boolean hasRideDetail() {
        return transfer != null && !transfer.isEmpty();
    }

    /**
     * 一段地铁乘坐。
     *
     * @param line        线路名，如「地铁1号线(西塱--广州东站)」
     * @param fromStation 上车站，如「陈家祠」
     * @param toStation   下车站，如「体育西路」
     * @param stopCount   坐几站
     * @param minutes     这段车上的时间
     * @param startTime   首班车时刻（可能为空）
     * @param endTime     末班车时刻（可能为空）
     */
    public record Ride(String line, String fromStation, String toStation,
                       int stopCount, int minutes, String startTime, String endTime) {
    }

    /**
     * 上下车的推荐出口。
     *
     * <p>「最优出口」的判定方式：把站点周边所有出口取出来，
     * 算每个出口到目标（起点 / 终点 POI）的**直线距离**，取最短的那个。
     * 用直线而不是真实步行路径，是因为出口距离通常只有几十米，
     * 直线排序和真实路径排序几乎总是一致，但能省掉 N 次路径规划请求。
     *
     * @param station   站名
     * @param exitName  出口名，如「A口」；查不到时为 null
     * @param walkMeters 从该出口到目标的直线距离（米）
     * @param guessed   true 表示出口是估算的（高德没有出口数据时退回站名）
     */
    public record StationExit(String station, String exitName, int walkMeters, boolean guessed) {
    }
}
