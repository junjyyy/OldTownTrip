package com.oldtown.trip.planner.core;

import java.time.LocalTime;

/**
 * 地铁末班车时刻的供给者。
 *
 * <h3>为什么需要这个接口</h3>
 * <p>{@link com.oldtown.trip.planner.model.Leg#lastDeparture()} 是末班车硬约束的唯一输入，
 * 但它的值从哪来，是 infra 层的事：
 * <ul>
 *   <li>高德的 transit 接口会直接返回 start_time/end_time；</li>
 *   <li>高德不可用（没配 Key、配额超限、或降级成直距估算）时，
 *       就得靠本地那张手工建的首末班车表。</li>
 * </ul>
 * <p>后者是本接口存在的意义。<b>没有它，一旦走了估算路径，
 * {@code lastDeparture} 就是 null，末班车约束会静默失效</b>——
 * 这正是本项目早期的一个真实缺陷：约束代码写对了，但数据永远是 null，
 * 等于这条硬约束从未生效过。
 *
 * <p>放在 planner 包内、只依赖 JDK，是为了守住"planner 可以完全离线单测"这条红线。
 */
@FunctionalInterface
public interface MetroTimetable {

    /**
     * 某个坐标附近站点当天最晚还能坐上的时刻。
     *
     * <p>同一站有多条线时取<b>最晚</b>的那条——乘客可以任选一条线路，
     * 只要还有一条在运营就算赶得上。这是偏宽松的近似，真实场景以具体线路为准。
     *
     * @return 没有站点数据时返回 {@code null}（调用方据此跳过该项校验）
     */
    LocalTime lastTrainNear(double lng, double lat);

    /** 空实现：任何查询都返回 null，等价于"没有末班车数据"。 */
    MetroTimetable NONE = (lng, lat) -> null;
}
