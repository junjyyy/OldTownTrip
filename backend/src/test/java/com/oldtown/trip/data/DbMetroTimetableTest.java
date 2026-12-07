package com.oldtown.trip.data;

import com.oldtown.trip.planner.core.MetroTimetable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 末班车查表的单测。
 *
 * <p>这个测试存在的理由：末班车是需求书点名的<b>硬约束</b>，
 * 而它曾经因为 {@code lastDeparture} 恒为 null 而静默失效——
 * 约束代码写对了、数据永远是 null，等于从来没校验过。
 * 这里把"查得到 / 查不到 / 取最晚"三种情况钉死。
 */
class DbMetroTimetableTest {

    /** 陈家祠站的真实坐标（1 号线，末班 23:30） */
    private static final double CHEN_CLAN_LNG = 113.2455;
    private static final double CHEN_CLAN_LAT = 23.1291;

    private static DbMetroTimetable table(List<DbMetroTimetable.Station> stations) {
        return new DbMetroTimetable(stations);
    }

    @Test
    @DisplayName("站边上的点能查到末班车")
    void findsNearbyStation() {
        DbMetroTimetable t = table(List.of(
                new DbMetroTimetable.Station("陈家祠", "1号线",
                        LocalTime.of(23, 30), CHEN_CLAN_LNG, CHEN_CLAN_LAT)));

        LocalTime last = t.lastTrainNear(CHEN_CLAN_LNG, CHEN_CLAN_LAT);

        assertNotNull(last);
        assertEquals(LocalTime.of(23, 30), last);
    }

    @Test
    @DisplayName("半径外查不到，返回 null 而不是瞎猜一个时间")
    void returnsNullOutsideRadius() {
        DbMetroTimetable t = table(List.of(
                new DbMetroTimetable.Station("陈家祠", "1号线",
                        LocalTime.of(23, 30), CHEN_CLAN_LNG, CHEN_CLAN_LAT)));

        // 广州塔一带，离陈家祠约 9km
        assertNull(t.lastTrainNear(113.3245, 23.1064));
    }

    @Test
    @DisplayName("多站重叠时取最晚的一班，不是第一条")
    void picksLatestAmongOverlapping() {
        // 公园前是 1/2 号线换乘，两条线末班车不同
        DbMetroTimetable t = table(List.of(
                new DbMetroTimetable.Station("公园前", "1号线",
                        LocalTime.of(23, 35), 113.2644, 23.1256),
                new DbMetroTimetable.Station("公园前", "2号线",
                        LocalTime.of(23, 50), 113.2644, 23.1256)));

        assertEquals(LocalTime.of(23, 50), t.lastTrainNear(113.2644, 23.1256));
    }

    @Test
    @DisplayName("空表返回 null，不抛异常")
    void emptyTable() {
        assertNull(table(List.of()).lastTrainNear(CHEN_CLAN_LNG, CHEN_CLAN_LAT));
        assertNull(table(List.of()).lastTrainNear(0, 0));
    }

    @Test
    @DisplayName("NONE 常量永远返回 null")
    void noneConstant() {
        assertNull(MetroTimetable.NONE.lastTrainNear(CHEN_CLAN_LNG, CHEN_CLAN_LAT));
    }

    @Test
    @DisplayName("站点数量可查（供监控/答辩展示）")
    void stationCount() {
        DbMetroTimetable t = table(List.of(
                new DbMetroTimetable.Station("A", "1号线", LocalTime.of(23, 0), 113.2, 23.1),
                new DbMetroTimetable.Station("B", "2号线", LocalTime.of(23, 10), 113.3, 23.2)));
        assertEquals(2, t.stationCount());
    }
}
