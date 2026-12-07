package com.oldtown.trip.planner.core;

/**
 * 广州地铁阶梯票价（自算，不调 API）。
 *
 * <p>规则来源：广州地铁官网票价规则
 * <ul>
 *   <li>起步 4 公里 2 元；</li>
 *   <li>4~12 公里，每递增 4 公里加 1 元；</li>
 *   <li>12~24 公里，每递增 6 公里加 1 元；</li>
 *   <li>24 公里以上，每递增 8 公里加 1 元；</li>
 *   <li>APM 线（珠江新城旅客自动输送系统）2 元单一票制。</li>
 * </ul>
 *
 * <p>需要澄清容易算错的地方：<b>票价只与里程有关，与经过多少站无关</b>。
 * 区间是"元"对应的<b>直达里程</b>，比如正好 4 公里是 2 元，4.01 公里就进下一档。
 * 这里用"分段累进"实现，返回值是整数元。
 *
 * <p>这是本项目的纯函数，零依赖，可被 JUnit 大量覆盖。
 */
public final class FareCalculator {

    /** 起步里程（米），此范围内 2 元 */
    private static final int BASE_DISTANCE = 4000;
    /** 起步价（元） */
    private static final int BASE_FARE = 2;

    /** 4~12km：每 4km 加 1 元 */
    private static final int SEG1_END = 12000;
    private static final int SEG1_STEP = 4000;

    /** 12~24km：每 6km 加 1 元 */
    private static final int SEG2_END = 24000;
    private static final int SEG2_STEP = 6000;

    /** 24km 以上：每 8km 加 1 元 */
    private static final int SEG3_STEP = 8000;

    private FareCalculator() {
    }

    /**
     * 按里程计算票价。
     *
     * @param meters 乘坐里程（米）
     * @return 票价（元）
     */
    public static int fareByMeters(double meters) {
        if (meters <= 0) {
            return BASE_FARE;
        }
        if (meters <= BASE_DISTANCE) {
            return BASE_FARE;
        }

        int fare = BASE_FARE;
        double remain = meters - BASE_DISTANCE;

        // 4~12 公里区间：全长 8 公里，每 4 公里加 1 元 → 最多加 2 元
        double seg1Length = SEG1_END - BASE_DISTANCE;         // 8000
        if (remain <= seg1Length) {
            fare += ceilDiv(remain, SEG1_STEP);
            return fare;
        }
        fare += (int) Math.ceil(seg1Length / SEG1_STEP);       // +2
        remain -= seg1Length;

        // 12~24 公里区间：全长 12 公里，每 6 公里加 1 元 → 最多加 2 元
        double seg2Length = SEG2_END - SEG1_END;               // 12000
        if (remain <= seg2Length) {
            fare += ceilDiv(remain, SEG2_STEP);
            return fare;
        }
        fare += (int) Math.ceil(seg2Length / SEG2_STEP);       // +2
        remain -= seg2Length;

        // 24 公里以上：每 8 公里加 1 元
        fare += ceilDiv(remain, SEG3_STEP);
        return fare;
    }

    /**
     * 按线路计算票价：APM 线固定 2 元，其余按里程。
     *
     * @param meters   里程（米）
     * @param lineName 线路名，如 "APM线" / "1号线"
     */
    public static int fareByLine(double meters, String lineName) {
        if (lineName != null && lineName.toUpperCase().contains("APM")) {
            return BASE_FARE;
        }
        return fareByMeters(meters);
    }

    private static int ceilDiv(double value, int step) {
        if (value <= 0) {
            return 0;
        }
        return (int) Math.ceil(value / step);
    }
}
