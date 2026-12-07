package com.oldtown.trip.planner.core;

import com.oldtown.trip.planner.model.Leg;
import com.oldtown.trip.planner.model.PlannerPoi;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TSP-TW 求解器测试。
 *
 * <p>重点不是"算得对不对"，而是"算出来的解一定走得通"——
 * 因为这是多约束项目的立身之本。
 */
class TspTwSolverTest {

    private final PlannerPoi hotel = PlannerPoi.depot(0, "酒店", 113.26, 23.13);

    private PlannerPoi poi(long id, String name, double lng, double lat,
                           LocalTime open, LocalTime close, int visit, String... tags) {
        return new PlannerPoi(id, name, lng, lat, open, close, visit, 20, 4.5, List.of(tags));
    }

    /** 所有点都在同一个位置，交通恒为 1 分钟，专门测构造与可行性。 */
    private static final TravelMatrix FLAT = (a, b) -> Leg.walk(1, 100);

    @Test
    @DisplayName("正常情况：能排出全部候选景点")
    void solvesAllCandidates() {
        TspTwSolver solver = new TspTwSolver(FLAT, TspTwSolver.PreferenceWeights.NEUTRAL);
        List<PlannerPoi> cands = List.of(
                poi(1, "A", 113.26, 23.13, LocalTime.of(9, 0), LocalTime.of(18, 0), 60),
                poi(2, "B", 113.26, 23.13, LocalTime.of(9, 0), LocalTime.of(18, 0), 60),
                poi(3, "C", 113.26, 23.13, LocalTime.of(9, 0), LocalTime.of(18, 0), 60)
        );
        List<PlannerPoi> route = solver.solve(hotel, cands, 5,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600);

        assertEquals(3, route.size());
        // 结果必须仍然可行
        assertTrue(new TimelineSimulator(FLAT).isFeasible(hotel, route,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600));
    }

    @Test
    @DisplayName("时间窗太紧：排不进去的景点会被跳过，而不是产生不可行解")
    void skipsInfeasibleCandidates() {
        TspTwSolver solver = new TspTwSolver(FLAT, TspTwSolver.PreferenceWeights.NEUTRAL);
        List<PlannerPoi> cands = List.of(
                // 只在 9:00-9:10 开，逛 60 分钟，必然进不去
                poi(1, "极窄窗口", 113.26, 23.13, LocalTime.of(9, 0), LocalTime.of(9, 10), 60),
                poi(2, "正常", 113.26, 23.13, LocalTime.of(9, 0), LocalTime.of(18, 0), 60)
        );
        List<PlannerPoi> route = solver.solve(hotel, cands, 5,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600);

        assertEquals(1, route.size());
        assertEquals("正常", route.get(0).name());
        assertTrue(new TimelineSimulator(FLAT).isFeasible(hotel, route,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600));
    }

    @Test
    @DisplayName("2-opt 不会接受破坏时间窗的更短路径")
    void twoOptRejectsInfeasibleSwap() {
        // 距离矩阵：A-B 近，A-C 近，B-C 远；但 B 有严格时间窗
        TravelMatrix asymmetric = (from, to) -> {
            if (from.id() == to.id()) {
                return Leg.walk(1, 10);
            }
            long a = Math.min(from.id(), to.id());
            long b = Math.max(from.id(), to.id());
            if (a == 0) {
                return Leg.walk(1, 10); // 酒店到任意点都 1 分钟
            }
            if (a == 1 && b == 2) {
                return Leg.walk(1, 10); // A-B 近
            }
            if (a == 1 && b == 3) {
                return Leg.walk(1, 10); // A-C 近
            }
            return Leg.walk(120, 10000); // B-C 很远
        };

        TspTwSolver solver = new TspTwSolver(asymmetric, TspTwSolver.PreferenceWeights.NEUTRAL);
        List<PlannerPoi> cands = List.of(
                poi(1, "A", 113.26, 23.13, LocalTime.of(9, 0), LocalTime.of(18, 0), 30),
                // B 必须在 10:00 前开始，否则关门
                poi(2, "B", 113.26, 23.13, LocalTime.of(9, 0), LocalTime.of(10, 0), 30),
                poi(3, "C", 113.26, 23.13, LocalTime.of(9, 0), LocalTime.of(18, 0), 30)
        );
        List<PlannerPoi> route = solver.solve(hotel, cands, 5,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600);

        // 核心断言：不管排成什么顺序，结果必须可行（B 不能被推过 10:00）
        assertTrue(new TimelineSimulator(asymmetric).isFeasible(hotel, route,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600),
                "路线不可行：" + route);
    }

    @Test
    @DisplayName("偏好权重能让命中标签的景点优先")
    void preferenceInfluencesOrder() {
        TspTwSolver solver = new TspTwSolver(FLAT,
                new TspTwSolver.PreferenceWeights(Set.of("历史文化"), 40));

        List<PlannerPoi> cands = List.of(
                poi(1, "普通景点", 113.26, 23.13, LocalTime.of(9, 0), LocalTime.of(18, 0), 30),
                poi(2, "博物馆", 113.26, 23.13, LocalTime.of(9, 0), LocalTime.of(18, 0), 30, "历史文化")
        );
        List<PlannerPoi> route = solver.solve(hotel, cands, 5,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600);

        assertEquals(2, route.size());
        assertEquals("博物馆", route.get(0).name(), "偏好命中的应排前面");
    }

    @Test
    @DisplayName("2-opt 交换函数只反转区间，不改变元素集合")
    void twoOptSwapIsPure() {
        List<Integer> src = List.of(1, 2, 3, 4, 5);
        List<Integer> out = TspTwSolver.twoOptSwap(src, 1, 3);

        assertEquals(List.of(1, 4, 3, 2, 5), out);
        assertEquals(List.of(1, 2, 3, 4, 5), src, "原列表不能被修改");
    }

    @Test
    @DisplayName("候选为空时返回空列表而不抛异常")
    void emptyCandidates() {
        TspTwSolver solver = new TspTwSolver(FLAT, TspTwSolver.PreferenceWeights.NEUTRAL);
        List<PlannerPoi> route = solver.solve(hotel, List.of(), 5,
                LocalTime.of(9, 0), LocalTime.of(20, 0), 600);
        assertTrue(route.isEmpty());
    }

    @Test
    @DisplayName("单景点不进入 2-opt，直接返回")
    void singleCandidate() {
        TspTwSolver solver = new TspTwSolver(FLAT, TspTwSolver.PreferenceWeights.NEUTRAL);
        List<PlannerPoi> route = solver.solve(hotel,
                List.of(poi(1, "唯一", 113.26, 23.13, LocalTime.of(9, 0), LocalTime.of(18, 0), 30)),
                5, LocalTime.of(9, 0), LocalTime.of(20, 0), 600);

        assertEquals(1, route.size());
        assertFalse(route.isEmpty());
    }
}
