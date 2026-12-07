package com.oldtown.trip.experiment;

import com.oldtown.trip.planner.core.TravelMatrix;
import com.oldtown.trip.planner.model.PlannerPoi;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * OR-Tools 对照基线的冒烟测试。
 *
 * <p>唯一目的：确认 native 库（jniortools.dll）能在本机加载、API 调用顺序正确、
 * 能解出一个不含 depot 的访问顺序。若 native 库缺失，本类会抛 {@link LinkageError}
 * 而非断言失败——这正是生产代码 {@code runOrtools} 要捕获并如实标注"跳过"的情况。
 */
class OrtoolsBaselineSolverTest {

    private static PlannerPoi poi(long id, String name, double lng, double lat) {
        return new PlannerPoi(id, name, lng, lat,
                LocalTime.of(9, 0), LocalTime.of(18, 0), 60, 0, 4.5, List.of());
    }

    @Test
    @DisplayName("OR-Tools 能解出不含 depot 的访问顺序")
    void solvesTrivialTour() {
        TravelMatrix matrix = TravelMatrix.haversine();
        OrtoolsBaselineSolver solver = new OrtoolsBaselineSolver(matrix);

        PlannerPoi depot = PlannerPoi.depot(1, "酒店", 113.2455, 23.1291);
        List<PlannerPoi> candidates = List.of(
                poi(2, "陈家祠", 113.245514, 23.129118),
                poi(3, "广州塔", 113.324524, 23.106400),
                poi(4, "沙面岛", 113.242318, 23.108576));

        List<PlannerPoi> order = solver.solve(
                depot, candidates, LocalTime.of(9, 0), LocalTime.of(19, 0), 600);

        assertNotNull(order, "OR-Tools 应返回一个顺序（哪怕为空），而不是 null");
        assertFalse(order.isEmpty(), "3 个点都应排得进去");
        assertTrue(order.containsAll(candidates), "顺序应覆盖全部候选点：" + order);
        assertFalse(order.contains(depot), "顺序里不该出现 depot");
    }
}
