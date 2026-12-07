package com.oldtown.trip.planner.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 广州地铁票价阶梯规则的单元测试。
 *
 * <p>这些用例直接对应需求书里抄下来的四条规则，答辩时可以直接展示。
 */
class FareCalculatorTest {

    @Test
    @DisplayName("起步 4 公里内一律 2 元")
    void baseFare() {
        assertEquals(2, FareCalculator.fareByMeters(0));
        assertEquals(2, FareCalculator.fareByMeters(500));
        assertEquals(2, FareCalculator.fareByMeters(4000));
    }

    @Test
    @DisplayName("4~12 公里：每 4 公里加 1 元")
    void segmentOne() {
        // 4.001km 进入第二档
        assertEquals(3, FareCalculator.fareByMeters(4001));
        assertEquals(3, FareCalculator.fareByMeters(8000));
        // 8.001km 进入第三档
        assertEquals(4, FareCalculator.fareByMeters(8001));
        assertEquals(4, FareCalculator.fareByMeters(12000));
    }

    @Test
    @DisplayName("12~24 公里：每 6 公里加 1 元")
    void segmentTwo() {
        assertEquals(5, FareCalculator.fareByMeters(12001));
        assertEquals(5, FareCalculator.fareByMeters(18000));
        assertEquals(6, FareCalculator.fareByMeters(18001));
        assertEquals(6, FareCalculator.fareByMeters(24000));
    }

    @Test
    @DisplayName("24 公里以上：每 8 公里加 1 元")
    void segmentThree() {
        assertEquals(7, FareCalculator.fareByMeters(24001));
        assertEquals(7, FareCalculator.fareByMeters(32000));
        assertEquals(8, FareCalculator.fareByMeters(32001));
        assertEquals(8, FareCalculator.fareByMeters(40000));
    }

    @Test
    @DisplayName("APM 线 2 元单一票制，与里程无关")
    void apmLine() {
        assertEquals(2, FareCalculator.fareByLine(30000, "APM线"));
        assertEquals(2, FareCalculator.fareByLine(1000, "apm"));
        // 非 APM 线按里程算
        assertEquals(6, FareCalculator.fareByLine(24000, "1号线"));
    }

    @Test
    @DisplayName("典型城市内行程的票价合理性抽样")
    void typicalTrips() {
        // 陈家祠 → 北京路：约 3.5km，2 元（4km 内）
        assertEquals(2, FareCalculator.fareByMeters(3500));
        // 陈家祠 → 广州塔：正好 8km，落在第二档终点，3 元
        assertEquals(3, FareCalculator.fareByMeters(8000));
        // 越秀公园 → 大学城：约 18km，5 元
        assertEquals(5, FareCalculator.fareByMeters(18000));
    }

    @Test
    @DisplayName("负里程与零里程不抛异常")
    void degenerateInput() {
        assertEquals(2, FareCalculator.fareByMeters(-100));
        assertEquals(2, FareCalculator.fareByMeters(0));
    }
}
