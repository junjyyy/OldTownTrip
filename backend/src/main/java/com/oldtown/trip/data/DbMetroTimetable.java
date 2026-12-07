package com.oldtown.trip.data;

import com.oldtown.trip.data.entity.MetroStation;
import com.oldtown.trip.planner.core.MetroTimetable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalTime;
import java.util.List;

/**
 * 基于 {@code metro_station} 手工表的末班车查询。
 *
 * <p>需求书要求"首末班车主用高德 transit 返回的 start_time/end_time，
 * 并对越秀—荔湾十几个站点手工建表交叉核对"。高德那条路走通时不需要这张表；
 * 一旦降级到直距估算，就靠它保住末班车这条硬约束。
 *
 * <h3>查表策略</h3>
 * <p>取坐标附近 {@link #SEARCH_RADIUS_METERS} 米内所有站点，返回其中<b>最晚</b>的末班车时刻。
 * 认为乘客可以步行到任一站点并任选一条线路。偏宽松，但比"约束永远不生效"好得多。
 *
 * <h3>启动时缓存</h3>
 * <p>站点表只有十几条、几乎不变，构造时一次性读进内存，避免每次路径查询都打数据库。
 */
@Component
public class DbMetroTimetable implements MetroTimetable {

    private static final Logger log = LoggerFactory.getLogger(DbMetroTimetable.class);

    /** 认为"可步行到站"的半径。800 米约等于步行 10 分钟，是常见的地铁覆盖范围。 */
    static final double SEARCH_RADIUS_METERS = 800;

    /** 站名、坐标、末班车（内存快照） */
    private final List<Station> stations;

    @Autowired
    public DbMetroTimetable(PoiRepository repository) {
        this(load(repository));
        log.info("地铁首末班车表已加载：{} 条记录", stations.size());
    }

    /** 测试用：直接注入站点快照，不碰数据库。 */
    DbMetroTimetable(List<Station> stations) {
        this.stations = List.copyOf(stations);
    }

    private static List<Station> load(PoiRepository repository) {
        return repository.allMetroStations().stream()
                .filter(s -> s.getLastTrain() != null
                        && s.getLng() != null && s.getLat() != null)
                .map(s -> new Station(
                        s.getStationName(), s.getLineName(), s.getLastTrain(),
                        s.getLng().doubleValue(), s.getLat().doubleValue()))
                .toList();
    }

    @Override
    public LocalTime lastTrainNear(double lng, double lat) {
        LocalTime latest = null;
        for (Station s : stations) {
            double meters = com.oldtown.trip.planner.core.TravelMatrix
                    .haversineMeters(lat, lng, s.lat(), s.lng());
            if (meters > SEARCH_RADIUS_METERS) {
                continue;
            }
            if (latest == null || s.lastTrain().isAfter(latest)) {
                latest = s.lastTrain();
            }
        }
        return latest;
    }

    /** 暴露给测试与监控：表里有多少站。 */
    public int stationCount() {
        return stations.size();
    }

    public record Station(String name, String line, LocalTime lastTrain, double lng, double lat) {
    }
}
