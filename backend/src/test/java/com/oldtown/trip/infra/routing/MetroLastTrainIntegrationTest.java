package com.oldtown.trip.infra.routing;

import com.oldtown.trip.data.PoiRepository;
import com.oldtown.trip.infra.AppProperties;
import com.oldtown.trip.infra.amap.AmapClient;
import com.oldtown.trip.data.DbMetroTimetable;
import com.oldtown.trip.planner.core.MetroTimetable;
import com.oldtown.trip.planner.core.TimelineSimulator;
import com.oldtown.trip.planner.model.DailyPlan;
import com.oldtown.trip.planner.model.Leg;
import com.oldtown.trip.planner.model.PlannerPoi;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 端到端验证：末班车数据真的从"高德/查表"一路传到了 {@link TimelineSimulator} 的硬校验。
 *
 * <p>这是本 bug 的核心防御测试。曾经的形态是：
 * <pre>
 *   CachedTravelMatrix.fetchFromAmap() → Leg.metro(..., null)   // 末班车恒 null
 *   TimelineSimulator: if (leg.isMetro() && leg.lastDeparture() != null && ...)  // 短路，永不触发
 * </pre>
 * 两处代码各自看都"对"，但契约断了。单元测试抓不到这种断裂，
 * 必须有一条用例从矩阵构造一直断言到 violations 列表。
 */
class MetroLastTrainIntegrationTest {

    /** 陈家祠 23:30 末班，广州塔 23:00 末班 */
    private static final MetroTimetable TIMETABLE = (lng, lat) ->
            // 广州塔（东侧，lng > 113.30）收车更早
            lng > 113.30 ? LocalTime.of(23, 0) : LocalTime.of(23, 30);

    private static PlannerPoi poi(long id, String name, double lng, double lat) {
        return new PlannerPoi(id, name, lng, lat,
                LocalTime.of(8, 0), LocalTime.of(23, 59), 60, 0, 4.5, List.of());
    }

    /** 把 Redis 换成永远 miss 的假实现，让矩阵每次都走回源逻辑 */
    @SuppressWarnings("unchecked")
    private static StringRedisTemplate emptyRedis() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(anyString())).thenReturn(null);
        return redis;
    }

    @Test
    @DisplayName("高德返回长距离步行 → 改判地铁 → 末班车非空 → 时间轴报出赶不上末班车")
    void endToEndFlagsMissedLastTrain() {
        // 高德说步行要 90 分钟，远超过地铁估算 → fetchFromAmap 会改判地铁
        AmapClient amap = mock(AmapClient.class);
        when(amap.walking(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(new AmapClient.AmapRoute(9000, 90));

        CachedTravelMatrix matrix = new CachedTravelMatrix(amap, emptyRedis(), TIMETABLE,
                new AppProperties());

        PlannerPoi hotel = PlannerPoi.depot(9_000_001L, "酒店", 113.2455, 23.1291);
        PlannerPoi tower = poi(9_000_002L, "广州塔", 113.3245, 23.1064);

        // 第一段：确认矩阵真的产出了非空的 lastDeparture
        Leg leg = matrix.between(hotel, tower);
        assertNotNull(leg.lastDeparture(),
                "矩阵产出的地铁段 lastDeparture 仍为 null —— 硬约束会再次静默失效");
        assertTrue(leg.isMetro(), "9km 距离应该走地铁而不是步行");

        // 第二段：把出发时间排到末班车之后，时间轴必须报违规
        // 广州塔末班 23:00，减去车程与进出站，最晚出发时刻一定早于 23:30
        DailyPlan plan = new TimelineSimulator(matrix)
                .simulate(hotel, List.of(tower),
                        LocalTime.of(23, 30), LocalTime.of(23, 59), 240, 1);

        assertFalse(plan.feasible(), "23:30 出发坐末班 23:00 的地铁，必须判定不可行");
        assertTrue(plan.violations().stream().anyMatch(v -> v.contains("末班车")),
                "违规列表里应该有末班车相关的说明，实际是：" + plan.violations());
    }

    @Test
    @DisplayName("白天的行程不因末班车被误杀")
    void daytimeUnaffected() {
        AmapClient amap = mock(AmapClient.class);
        when(amap.walking(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(new AmapClient.AmapRoute(9000, 90));

        CachedTravelMatrix matrix = new CachedTravelMatrix(amap, emptyRedis(), TIMETABLE,
                new AppProperties());
        PlannerPoi hotel = PlannerPoi.depot(9_000_001L, "酒店", 113.2455, 23.1291);
        PlannerPoi tower = poi(9_000_002L, "广州塔", 113.3245, 23.1064);

        DailyPlan plan = new TimelineSimulator(matrix)
                .simulate(hotel, List.of(tower),
                        LocalTime.of(9, 0), LocalTime.of(19, 0), 600, 1);

        assertTrue(plan.feasible(), "早上出发不该被末班车约束卡住：" + plan.violations());
    }
}
