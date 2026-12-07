package com.oldtown.trip.infra.routing;

import com.oldtown.trip.data.DbMetroTimetable;
import com.oldtown.trip.infra.AppProperties;
import com.oldtown.trip.infra.amap.AmapClient;
import com.oldtown.trip.planner.core.MetroTimetable;
import com.oldtown.trip.planner.model.Leg;
import com.oldtown.trip.planner.model.PlannerPoi;
import com.oldtown.trip.planner.model.TransportMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;

/**
 * 末班车接入的正向验证。
 *
 * <p>这个类的由来：项目早期 {@code Leg.metro(..., null)} 把末班车参数写死成 null，
 * 导致 {@link com.oldtown.trip.planner.core.TimelineSimulator} 里那条
 * "赶不上末班车"的硬约束<b>从未触发过</b>。
 * 约束代码看着没问题、测试也没报错，因为有值的输入永远不会出现。
 *
 * <p>所以这里不测"约束能不能算"，而测<b>"数据到底有没有传进去"</b>：
 * 只要 {@code lastDeparture} 还是 null，这里的用例就会红。
 */
class CachedTravelMatrixMetroTest {

    /** 终点附近有一个 23:30 收车的站 */
    private static final MetroTimetable TABLE = (lng, lat) -> LocalTime.of(23, 30);

    private static PlannerPoi poi(long id, String name, double lng, double lat) {
        return new PlannerPoi(id, name, lng, lat,
                LocalTime.of(8, 0), LocalTime.of(22, 0), 90, 0, 4.5, List.of());
    }

    /** 只测纯函数，不需要真的调高德/Reds */
    private static CachedTravelMatrix matrix(MetroTimetable timetable) {
        return new CachedTravelMatrix(
                mock(AmapClient.class), mock(StringRedisTemplate.class), timetable,
                new AppProperties());
    }

    @Test
    @DisplayName("末班车会从查表结果推导出来，不是 null")
    void lastDepartureIsPopulated() {
        CachedTravelMatrix m = matrix(TABLE);
        PlannerPoi from = poi(1, "起点", 113.26, 23.13);
        PlannerPoi to = poi(2, "终点", 113.32, 23.10);

        // 车程 20 分钟，末班 23:30 → 最晚出发 23:30 - 20 - 8 = 23:02
        LocalTime last = m.lastDepartureFor(from, to, 20);

        assertNotNull(last, "末班车为 null 说明数据没接上，硬约束会静默失效");
        assertEquals(LocalTime.of(23, 2), last);
    }

    @Test
    @DisplayName("查不到站点时返回 null，让上层跳过校验而不是编一个时间")
    void noStationMeansNull() {
        CachedTravelMatrix m = matrix(MetroTimetable.NONE);
        assertNull(m.lastDepartureFor(poi(1, "a", 113.2, 23.1), poi(2, "b", 113.3, 23.2), 20));
    }

    @Test
    @DisplayName("给地铁段补末班车：步行段不动")
    void withLastDepartureOnlyTouchesMetro() {
        CachedTravelMatrix m = matrix(TABLE);
        PlannerPoi from = poi(1, "起点", 113.26, 23.13);
        PlannerPoi to = poi(2, "终点", 113.32, 23.10);

        Leg walk = Leg.walk(10, 700);
        assertEquals(walk, m.withLastDeparture(walk, from, to),
                "步行段不该被改成地铁");

        Leg metro = Leg.metro(20, 4000, 3, null);
        Leg fixed = m.withLastDeparture(metro, from, to);
        assertEquals(TransportMode.METRO, fixed.mode());
        assertEquals(3, fixed.fareYuan());
        assertNotNull(fixed.lastDeparture());
    }

    @Test
    @DisplayName("已经有末班车的段不被覆盖")
    void keepsExistingLastDeparture() {
        CachedTravelMatrix m = matrix(TABLE);
        LocalTime original = LocalTime.of(22, 0);
        Leg metro = Leg.metro(20, 4000, 3, original);

        Leg result = m.withLastDeparture(metro, poi(1, "a", 113.2, 23.1), poi(2, "b", 113.3, 23.2));

        assertEquals(original, result.lastDeparture());
    }

    @Test
    @DisplayName("真实站表（走 PoiRepository 加载路径）也能推出末班车")
    void worksWithRealStationTable() {
        // 用 mock 的 repository 走真正的加载路径：过滤 + 坐标转换都过一遍
        com.oldtown.trip.data.entity.MetroStation station =
                new com.oldtown.trip.data.entity.MetroStation();
        station.setStationName("体育西路");
        station.setLineName("1号线");
        station.setLastTrain(LocalTime.of(23, 20));
        station.setLng(new java.math.BigDecimal("113.3215"));
        station.setLat(new java.math.BigDecimal("23.1330"));

        com.oldtown.trip.data.PoiRepository repo =
                mock(com.oldtown.trip.data.PoiRepository.class);
        org.mockito.Mockito.when(repo.allMetroStations()).thenReturn(List.of(station));

        DbMetroTimetable real = new DbMetroTimetable(repo);

        CachedTravelMatrix m = matrix(real);
        LocalTime last = m.lastDepartureFor(
                poi(1, "起点", 113.26, 23.13),
                poi(2, "体育西路", 113.3215, 23.1330),
                15);

        assertNotNull(last);
        // 23:20 - 15 - 8 = 22:57
        assertEquals(LocalTime.of(22, 57), last);
    }
}
