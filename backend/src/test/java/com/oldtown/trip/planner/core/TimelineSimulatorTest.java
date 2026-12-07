package com.oldtown.trip.planner.core;

import com.oldtown.trip.planner.model.DailyPlan;
import com.oldtown.trip.planner.model.PlannerPoi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 时间轴模拟器的单元测试 —— 本项目最该被测透的类。
 *
 * <p>这里刻意构造各种"看起来能排、实际排不进去"的场景，
 * 因为答辩最容易被问的就是"你怎么保证排出来的行程真的走得通"。
 */
class TimelineSimulatorTest {

    private TimelineSimulator simulator;

    /** 所有测试共用的"固定耗时矩阵"：任意两点 10 分钟，方便手算。 */
    private static final TravelMatrix FIXED_10MIN = (from, to) -> com.oldtown.trip.planner.model.Leg.walk(10, 800);

    @BeforeEach
    void setUp() {
        simulator = new TimelineSimulator(FIXED_10MIN);
    }

    private PlannerPoi poi(long id, String name, LocalTime open, LocalTime close, int visit) {
        return new PlannerPoi(id, name, 113.26, 23.13, open, close, visit, 0, 4.5, List.of());
    }

    private PlannerPoi hotel() {
        return PlannerPoi.depot(0, "酒店", 113.26, 23.13);
    }

    @Test
    @DisplayName("正常顺序：9:00 出发，一路走下来全部可行")
    void normalDay() {
        List<PlannerPoi> seq = List.of(
                poi(1, "陈家祠", LocalTime.of(9, 0), LocalTime.of(17, 0), 90),
                poi(2, "上下九", LocalTime.of(10, 0), LocalTime.of(22, 0), 60)
        );
        DailyPlan plan = simulator.simulate(hotel(), seq,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600, 1);

        assertTrue(plan.feasible(), "应可行，违反项：" + plan.violations());
        assertEquals(2, plan.stops().size());

        // 9:00 出发 + 10 分钟到陈家祠 = 9:10 到达
        assertEquals(LocalTime.of(9, 10), plan.stops().get(0).arrive());
        // 9:10 开始，游 90 分钟 → 10:40 离开
        assertEquals(LocalTime.of(10, 40), plan.stops().get(0).leave());
        // 再走 10 分钟 → 10:50 到上下九
        assertEquals(LocalTime.of(10, 50), plan.stops().get(1).arrive());
        assertEquals(LocalTime.of(11, 50), plan.stops().get(1).leave());
    }

    @Test
    @DisplayName("早到要等开门：8:40 到但 9:00 才开门")
    void waitForOpening() {
        List<PlannerPoi> seq = List.of(
                poi(1, "博物馆", LocalTime.of(9, 0), LocalTime.of(17, 0), 60)
        );
        DailyPlan plan = simulator.simulate(hotel(), seq,
                LocalTime.of(8, 30), LocalTime.of(20, 0), 600, 1);

        assertTrue(plan.feasible());
        assertEquals(LocalTime.of(8, 40), plan.stops().get(0).arrive());
        assertEquals(LocalTime.of(9, 0), plan.stops().get(0).start());
        assertEquals(20, plan.stops().get(0).waitMinutes());
    }

    @Test
    @DisplayName("逛不完关门：16:30 到，要逛 90 分钟，17:00 关门 → 不可行")
    void cannotFinishBeforeClose() {
        List<PlannerPoi> seq = List.of(
                poi(1, "晚关门景点", LocalTime.of(9, 0), LocalTime.of(17, 0), 90)
        );
        DailyPlan plan = simulator.simulate(hotel(), seq,
                LocalTime.of(16, 20), LocalTime.of(20, 0), 600, 1);

        assertFalse(plan.feasible());
        assertTrue(plan.violations().stream().anyMatch(v -> v.contains("逛不完")));
    }

    @Test
    @DisplayName("超出每日时长上限 → 不可行")
    void exceedsDailyLimit() {
        List<PlannerPoi> seq = List.of(
                poi(1, "A", LocalTime.of(8, 0), LocalTime.of(22, 0), 120),
                poi(2, "B", LocalTime.of(8, 0), LocalTime.of(22, 0), 120)
        );
        // 两站共 240 分钟游览 + 20 分钟交通 = 260，上限给 200
        DailyPlan plan = simulator.simulate(hotel(), seq,
                LocalTime.of(9, 0), LocalTime.of(21, 0), 200, 1);

        assertFalse(plan.feasible());
        assertTrue(plan.violations().stream().anyMatch(v -> v.contains("每日时长上限")));
    }

    @Test
    @DisplayName("超过每日结束时刻 → 不可行（天黑前必须收尾）")
    void exceedsDayEnd() {
        List<PlannerPoi> seq = List.of(
                poi(1, "远景点", LocalTime.of(8, 0), LocalTime.of(23, 0), 180)
        );
        DailyPlan plan = simulator.simulate(hotel(), seq,
                LocalTime.of(17, 0), LocalTime.of(19, 0), 600, 1);

        assertFalse(plan.feasible());
        assertTrue(plan.violations().stream().anyMatch(v -> v.contains("超过每日结束时刻")));
    }

    @Test
    @DisplayName("地铁末班车：末班 22:30，22:45 想出发 → 不可行")
    void missedLastMetro() {
        TravelMatrix metroMatrix = (from, to) -> com.oldtown.trip.planner.model.Leg
                .metro(25, 12000, 4, LocalTime.of(22, 30));
        TimelineSimulator sim = new TimelineSimulator(metroMatrix);

        List<PlannerPoi> seq = List.of(
                poi(1, "夜间景点", LocalTime.of(0, 0), LocalTime.of(23, 59), 30)
        );
        DailyPlan plan = sim.simulate(hotel(), seq,
                LocalTime.of(22, 45), LocalTime.of(23, 59), 600, 1);

        assertFalse(plan.feasible());
        assertTrue(plan.violations().stream().anyMatch(v -> v.contains("末班车")));
    }

    @Test
    @DisplayName("空序列不报错")
    void emptySequence() {
        DailyPlan plan = simulator.simulate(hotel(), List.of(),
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600, 1);

        assertTrue(plan.feasible());
        assertEquals(0, plan.stops().size());
        assertEquals(0, plan.totalMinutes());
        assertEquals(0, plan.travelMinutes());
    }

    @Test
    @DisplayName("isFeasible 与 simulate 结论必须一致")
    void feasibilityConsistentWithSimulate() {
        List<PlannerPoi> ok = List.of(
                poi(1, "A", LocalTime.of(9, 0), LocalTime.of(17, 0), 60)
        );
        assertTrue(simulator.isFeasible(hotel(), ok,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600));
        assertTrue(simulator.simulate(hotel(), ok,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600, 1).feasible());

        List<PlannerPoi> bad = List.of(
                poi(1, "A", LocalTime.of(9, 0), LocalTime.of(10, 0), 90)
        );
        assertFalse(simulator.isFeasible(hotel(), bad,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600));
        assertFalse(simulator.simulate(hotel(), bad,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600, 1).feasible());
    }

    @Test
    @DisplayName("多站串联时交通时间会累加")
    void travelAccumulates() {
        List<PlannerPoi> seq = List.of(
                poi(1, "A", LocalTime.of(8, 0), LocalTime.of(20, 0), 60),
                poi(2, "B", LocalTime.of(8, 0), LocalTime.of(20, 0), 60),
                poi(3, "C", LocalTime.of(8, 0), LocalTime.of(20, 0), 60)
        );
        DailyPlan plan = simulator.simulate(hotel(), seq,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600, 1);

        // 3 段交通 × 10 分钟
        assertEquals(30, plan.travelMinutes());
        // 总时长 = 30 交通 + 180 游览
        assertEquals(210, plan.totalMinutes());
    }
}
