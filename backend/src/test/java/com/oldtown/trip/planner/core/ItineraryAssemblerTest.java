package com.oldtown.trip.planner.core;

import com.oldtown.trip.planner.model.Itinerary;
import com.oldtown.trip.planner.model.PlannerPoi;
import com.oldtown.trip.planner.model.Stop;
import com.oldtown.trip.planner.model.TripRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 分层拼装的端到端测试（纯算法层，不碰 Spring / 数据库）。
 *
 * <p>这是"阶段 3 验收"的证据：<b>不依赖 AI、不依赖外部 API</b>，
 * 给定 POI 和距离矩阵就能产出一条完整、可行、可解释的行程。
 */
class ItineraryAssemblerTest {

    private final PlannerPoi hotel = PlannerPoi.depot(1, "东方宾馆", 113.260118, 23.130512);

    /** 一切都在 10 分钟车程内的小世界。 */
    private static final TravelMatrix FLAT = (a, b) -> a.id() == b.id()
            ? com.oldtown.trip.planner.model.Leg.walk(0, 0)
            : com.oldtown.trip.planner.model.Leg.walk(10, 700);

    private PlannerPoi attraction(long id, String name, String... tags) {
        return new PlannerPoi(id, name, 113.26, 23.13,
                LocalTime.of(9, 0), LocalTime.of(18, 0), 90, 20, 4.5, List.of(tags));
    }

    private PlannerPoi restaurant(long id, String name, double avgCost) {
        return new PlannerPoi(id, name, 113.26, 23.13,
                LocalTime.of(10, 0), LocalTime.of(22, 0), 60, avgCost, 4.4,
                List.of("粤菜", "用餐"));
    }

    private TripRequest request(int days, double budget, List<String> tags) {
        return new TripRequest(days, LocalDate.now().plusDays(1),
                LocalTime.of(9, 0), LocalTime.of(19, 0), 600, budget,
                "朋友", tags, 1L, List.of());
    }

    @Test
    @DisplayName("单日行程：包含景点、午餐、并且全部可行")
    void singleDayWithMeal() {
        ItineraryAssembler assembler = new ItineraryAssembler(FLAT,
                TspTwSolver.PreferenceWeights.NEUTRAL);

        List<PlannerPoi> attractions = List.of(
                attraction(10, "陈家祠", "历史文化"),
                attraction(11, "沙面", "历史文化"),
                attraction(12, "越秀公园", "自然景观")
        );
        List<PlannerPoi> restaurants = List.of(
                restaurant(20, "陶陶居", 120),
                restaurant(21, "银记肠粉", 25)
        );

        Itinerary it = assembler.assemble(request(1, 500, List.of()),
                hotel, attractions, restaurants, null);

        assertNotNull(it);
        assertEquals(1, it.days().size());
        assertTrue(it.feasible(), "应可行，违反项：" + ConstraintChecker.hardViolations(it));
        assertEquals(1, it.hotel().id());
    }

    @Test
    @DisplayName("两日行程：同一景点不会被安排两次")
    void twoDaysNoDuplicate() {
        ItineraryAssembler assembler = new ItineraryAssembler(FLAT,
                TspTwSolver.PreferenceWeights.NEUTRAL);

        List<PlannerPoi> attractions = java.util.stream.LongStream.rangeClosed(10, 17)
                .mapToObj(i -> attraction(i, "景点" + i, "历史文化"))
                .toList();
        List<PlannerPoi> restaurants = List.of(
                restaurant(20, "陶陶居", 120),
                restaurant(21, "银记", 25),
                restaurant(22, "点都德", 100)
        );

        Itinerary it = assembler.assemble(request(2, 1000, List.of()),
                hotel, attractions, restaurants, null);

        assertEquals(2, it.days().size());

        List<Long> ids = it.days().stream()
                .flatMap(d -> d.stops().stream())
                .map(s -> s.poi().id())
                .filter(id -> id >= 10 && id < 20)
                .toList();
        assertEquals(ids.size(), ids.stream().distinct().count(), "景点不应重复：" + ids);
    }

    @Test
    @DisplayName("每个停留点都有'为什么这样排'的理由")
    void everyStopHasReason() {
        ItineraryAssembler assembler = new ItineraryAssembler(FLAT,
                TspTwSolver.PreferenceWeights.NEUTRAL);

        Itinerary it = assembler.assemble(request(1, 500, List.of("历史文化")),
                hotel,
                List.of(attraction(10, "陈家祠", "历史文化"),
                        attraction(11, "沙面", "历史文化")),
                List.of(restaurant(20, "陶陶居", 120)),
                null);

        List<Stop> stops = it.days().get(0).stops();
        assertFalse(stops.isEmpty());
        for (Stop s : stops) {
            assertNotNull(s.reason(), s.poi().name() + " 缺少排序理由");
            assertFalse(s.reason().isBlank(), s.poi().name() + " 理由为空");
        }
    }

    @Test
    @DisplayName("偏好标签影响排序：命中偏好排在前面")
    void preferenceAffectsOrder() {
        ItineraryAssembler assembler = new ItineraryAssembler(FLAT,
                new TspTwSolver.PreferenceWeights(java.util.Set.of("博物馆"), 40));

        PlannerPoi museum = new PlannerPoi(10, "粤剧艺术博物馆", 113.26, 23.13,
                LocalTime.of(9, 0), LocalTime.of(18, 0), 90, 0, 4.0, List.of("博物馆", "室内"));
        PlannerPoi park = new PlannerPoi(11, "流花湖公园", 113.26, 23.13,
                LocalTime.of(9, 0), LocalTime.of(18, 0), 90, 0, 4.9, List.of("自然景观", "室外"));

        Itinerary it = assembler.assemble(request(1, 500, List.of("博物馆")),
                hotel, List.of(park, museum), List.of(), null);

        List<Stop> stops = it.days().get(0).stops();
        assertFalse(stops.isEmpty());
        assertEquals("粤剧艺术博物馆", stops.get(0).poi().name(),
                "博物馆应因偏好权重排在前面，实际顺序：" + stops.stream().map(s -> s.poi().name()).toList());
    }

    @Test
    @DisplayName("雨天会产出天气建议，但不阻断行程")
    void rainGivesSuggestionButStillFeasible() {
        ItineraryAssembler assembler = new ItineraryAssembler(FLAT,
                TspTwSolver.PreferenceWeights.NEUTRAL);

        Itinerary it = assembler.assemble(request(1, 500, List.of()),
                hotel,
                List.of(attraction(10, "沙面", "室外")),
                List.of(),
                new ItineraryAssembler.WeatherBrief(12.0, 26));

        assertTrue(it.feasible(), "下雨不应该让行程不可行");
        assertTrue(it.suggestions().stream().anyMatch(s -> s.contains("雨")),
                "应给出雨天建议，实际：" + it.suggestions());
    }

    @Test
    @DisplayName("两天行程里只有第 2 天下雨：建议必须点名第 2 天，不能含糊说\"当日\"")
    void weatherSuggestionNamesTheRightDay() {
        ItineraryAssembler assembler = new ItineraryAssembler(FLAT,
                TspTwSolver.PreferenceWeights.NEUTRAL);

        // 第 1 天晴，第 2 天大雨
        var days = List.of(
                new ItineraryAssembler.WeatherBrief.DayWeather(
                        java.time.LocalDate.of(2026, 11, 24), "晴", 0, 26),
                new ItineraryAssembler.WeatherBrief.DayWeather(
                        java.time.LocalDate.of(2026, 11, 25), "大雨", 18.0, 24));

        Itinerary it = assembler.assemble(request(2, 500, List.of()), hotel,
                List.of(attraction(10, "沙面", "室外"), attraction(11, "陈家祠", "室外")),
                List.of(),
                new ItineraryAssembler.WeatherBrief(days));

        List<String> rainLines = it.suggestions().stream()
                .filter(s -> s.contains("雨"))
                .toList();
        assertEquals(1, rainLines.size(), "只有一天下雨，应只出一条雨提示：" + it.suggestions());
        String line = rainLines.get(0);
        assertTrue(line.contains("第 2 天"), "必须指明是第 2 天，实际：" + line);
        assertTrue(line.contains("11-25"), "必须带上具体日期，实际：" + line);
        assertFalse(line.contains("当日"), "不该再用含糊的\"当日\"，实际：" + line);
    }

    @Test
    @DisplayName("天气只覆盖第 1 天时，第 2 天不能借用第 1 天的数据（编造数据比没数据更糟）")
    void missingDayWeatherIsNotBorrowed() {
        var brief = new ItineraryAssembler.WeatherBrief(List.of(
                new ItineraryAssembler.WeatherBrief.DayWeather(
                        java.time.LocalDate.of(2026, 11, 24), "大雨", 20.0, 24)));

        assertNotNull(brief.forDay(1), "第 1 天有数据");
        assertNull(brief.forDay(2), "第 2 天没有数据时必须返回 null，不能拿第 1 天的顶替");
        assertEquals(1, brief.coveredDays());
    }

    @Test
    @DisplayName("全晴天时不出任何雨天提示")
    void noRainNoSuggestion() {
        ItineraryAssembler assembler = new ItineraryAssembler(FLAT,
                TspTwSolver.PreferenceWeights.NEUTRAL);

        Itinerary it = assembler.assemble(request(1, 500, List.of()), hotel,
                List.of(attraction(10, "沙面", "室外")), List.of(),
                new ItineraryAssembler.WeatherBrief(List.of(
                        new ItineraryAssembler.WeatherBrief.DayWeather(
                                java.time.LocalDate.of(2026, 11, 24), "晴", 0, 26))));

        assertTrue(it.suggestions().stream().noneMatch(s -> s.contains("雨")),
                "晴天不该有雨提示，实际：" + it.suggestions());
    }

    @Test
    @DisplayName("没有餐厅时不报错，只是没有用餐点")
    void withoutRestaurants() {
        ItineraryAssembler assembler = new ItineraryAssembler(FLAT,
                TspTwSolver.PreferenceWeights.NEUTRAL);

        Itinerary it = assembler.assemble(request(1, 500, List.of()),
                hotel, List.of(attraction(10, "陈家祠", "历史文化")), List.of(), null);

        assertNotNull(it);
        assertTrue(it.feasible());
    }

    @Test
    @DisplayName("指标计算：偏好满足度与预算偏差在 0~1 量级")
    void metricsSane() {
        ItineraryAssembler assembler = new ItineraryAssembler(FLAT,
                TspTwSolver.PreferenceWeights.NEUTRAL);

        TripRequest req = request(1, 100, List.of("历史文化"));
        Itinerary it = assembler.assemble(req, hotel,
                List.of(attraction(10, "陈家祠", "历史文化")), List.of(), null);

        var metrics = assembler.measure(it, req, 5, 0);
        assertTrue(metrics.preferenceScore() >= 0 && metrics.preferenceScore() <= 1);
        assertTrue(metrics.budgetDeviation() >= 0);
    }
}
