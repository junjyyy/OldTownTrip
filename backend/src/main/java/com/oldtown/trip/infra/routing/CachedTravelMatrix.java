package com.oldtown.trip.infra.routing;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.oldtown.trip.common.BizException;
import com.oldtown.trip.infra.AppProperties;
import com.oldtown.trip.infra.amap.AmapClient;
import com.oldtown.trip.planner.core.FareCalculator;
import com.oldtown.trip.planner.core.MetroTimetable;
import com.oldtown.trip.planner.core.TravelMatrix;
import com.oldtown.trip.planner.model.Leg;
import com.oldtown.trip.planner.model.PlannerPoi;
import com.oldtown.trip.planner.model.TransportMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 生产环境的两级缓存的交通矩阵：Caffeine（进程内）+ Redis（跨进程）。
 *
 * <h3>为什么要两级</h3>
 * <ul>
 *   <li><b>Caffeine</b>：同一批规划里会重复查同样的两点（2-opt 每次交换都查），
 *       内存命中只要微秒级，TTL 5~10 分钟足够；</li>
 *   <li><b>Redis</b>：跨重启、跨实例复用，TTL 数天，
 *       但<b>绝不设永久</b>——高德的数据会更新，永久缓存会一直返回旧数据。</li>
 * </ul>
 *
 * <h3>Key 设计</h3>
 * <p>{@code route:v2:MD5(起lng,起lat,终lng,终lat,方式)}。用 MD5 是为了让 Key 定长、
 * 且不会因为浮点数精度差异导致缓存穿透。
 * <b>v2</b>：旧格式（v1）没存 {@code lastDeparture}，命中后会退回 null 使末班车约束失效；
 * 升版让旧缓存自然作废，不必手工 Redis {@code FLUSHDB}。
 *
 * <h3>降级</h3>
 * <p>高德失败（超时、配额、未配 Key）时，退回 Haversine 直线距离 × 经验系数，
 * 并把 {@code estimated} 标为 true，前端据此提示"交通时间为估算值"。
 */
@Component
public class CachedTravelMatrix implements TravelMatrix {

    private static final Logger log = LoggerFactory.getLogger(CachedTravelMatrix.class);

    /** Redis TTL：30 天太长，高德数据会变；3 天是比较稳的折中 */
    private static final Duration REDIS_TTL = Duration.ofDays(3);

    /** 查地铁出口的搜索半径（米）：出口离站体通常 50~300 米 */
    private static final int EXIT_RADIUS = 500;

    /** Caffeine 本地缓存：10 分钟、最多 5000 条 */
    private static final Cache<String, Leg> LOCAL = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(10))
            .maximumSize(5000)
            .build();

    private final AmapClient amapClient;
    private final StringRedisTemplate redis;
    private final AppProperties app;

    /** 末班车来源：高德拿不到时用它，避免 lastDeparture 恒为 null 导致硬约束失效 */
    private final MetroTimetable metroTimetable;

    /** 兜底实现，与 planner 里的 haversine 保持同一套系数 */
    private final TravelMatrix fallback = TravelMatrix.haversine();

    /** 记录降级次数，给答辩时的"AI/外部依赖降级触发率"指标用 */
    private long degradedCount = 0;

    public CachedTravelMatrix(AmapClient amapClient, StringRedisTemplate redis,
                              MetroTimetable metroTimetable, AppProperties app) {
        this.amapClient = amapClient;
        this.redis = redis;
        this.metroTimetable = metroTimetable;
        this.app = app;
    }

    @Override
    public Leg between(PlannerPoi from, PlannerPoi to) {
        if (from.id() == to.id()) {
            return Leg.walk(1, 0);
        }

        // 离线模式：不碰高德、不碰 Redis，全程 Haversine 估算
        if (app.isOffline()) {
            return withLastDeparture(fallback.between(from, to), from, to);
        }

        String key = cacheKey(from, to);

        // ---- L1：Caffeine ----
        Leg hit = LOCAL.getIfPresent(key);
        if (hit != null) {
            return hit;
        }

        // ---- L2：Redis ----
        Leg fromRedis = readRedis(key);
        if (fromRedis != null) {
            Leg enriched = enrichIfNeeded(fromRedis, from, to);
            LOCAL.put(key, enriched);
            return enriched;
        }

        // ---- 回源：高德 ----
        Leg computed = fetchFromAmap(from, to);
        LOCAL.put(key, computed);
        writeRedis(key, computed);
        return computed;
    }

    /**
     * 直距超过 1 公里时更倾向于步行还是地铁？
     *
     * <p>本项目做一个简化但可解释的判断：先算步行耗时，再算"步行到地铁站 + 坐车 + 出站"
     * 的总耗时，谁短选谁。因为真实站点数据需要额外接口，这里用直线距离乘系数估算，
     * 并标注 estimated，避免把估算值当成精确值展示。
     */
    private Leg fetchFromAmap(PlannerPoi from, PlannerPoi to) {
        try {
            AmapClient.AmapRoute route = amapClient.walking(from.lng(), from.lat(), to.lng(), to.lat());
            int meters = route.meters();
            int minutes = route.minutes();

            // 超过 1.5 公里，地铁通常更快
            if (meters > 1500) {
                Leg metro = tryMetro(from, to, minutes);
                if (metro != null) {
                    return metro;
                }
            }
            return Leg.walk(minutes, meters);
        } catch (BizException e) {
            // 未配 Key / 配额超限 / 网络失败 → 降级为直线估算
            degradedCount++;
            log.debug("高德不可用，降级直距估算：{} -> {} ({})", from.name(), to.name(), e.getMessage());
            return withLastDeparture(fallback.between(from, to), from, to);
        } catch (Exception e) {
            degradedCount++;
            log.warn("交通查询异常，降级直距估算：{} -> {}", from.name(), to.name(), e);
            return withLastDeparture(fallback.between(from, to), from, to);
        }
    }

    /**
     * 这段地铁的最晚可出发时刻。
     *
     * <p>用<b>终点</b>附近站点的末班车：乘客到站后还要步行去景点，
     * 末班车约束的作用是"别把行程排到地铁收车之后还指望坐地铁"，
     * 因此以能到达目的地为准。减去车程与出站步行，得到最晚出发时刻。
     *
     * @return 查不到站点数据时返回 null（上层会跳过该项校验）
     */
    LocalTime lastDepartureFor(PlannerPoi from, PlannerPoi to, int rideMinutes) {
        LocalTime arriveStation = metroTimetable.lastTrainNear(to.lng(), to.lat());
        if (arriveStation == null) {
            return null;
        }
        // 预留 8 分钟：等车 + 进出站步行
        LocalTime latest = arriveStation.minusMinutes(rideMinutes + 8L);
        return latest.isBefore(LocalTime.MIN) ? LocalTime.MIN : latest;
    }

    /** 给兜底 Leg 补上末班车信息：地铁段才需要，步行返回原值。 */
    Leg withLastDeparture(Leg leg, PlannerPoi from, PlannerPoi to) {
        if (!leg.isMetro() || leg.lastDeparture() != null) {
            return leg;
        }
        LocalTime last = lastDepartureFor(from, to, leg.minutes());
        if (last == null) {
            return leg;
        }
        return new Leg(leg.minutes(), leg.meters(), leg.mode(),
                leg.fareYuan(), last, leg.estimated(),
                leg.transfer(), leg.entryExit());
    }

    /**
     * 尝试用真实的公交/地铁换乘方案替代直线估算。
     *
     * <p>相比旧做法（直线 × 1.2 估距离、除以 583 估时长），走真实接口有三个好处：
     * <ol>
     *   <li>线路、上下车站、换乘点都是真的，能直接展示"坐 1 号线到体育西路换 3 号线"；</li>
     *   <li>首末班车直接来自高德，不用再靠本地站点表反推；</li>
     *   <li>耗时包含候车与进出站，比经验公式准。</li>
     * </ol>
     *
     * <p><b>但仍然做一次合理性判断</b>：如果高德给的公交方案比步行还慢（短距离常见），
     * 就放弃它——这是"真实数据 + 常识兜底"，不是盲目相信接口。
     *
     * @return 地铁方案；不可用或不划算时返回 {@code null}，调用方退回步行
     */
    private Leg tryMetro(PlannerPoi from, PlannerPoi to, int walkMinutes) {
        AmapClient.AmapTransit transit;
        try {
            transit = amapClient.transit(from.lng(), from.lat(), to.lng(), to.lat(), null);
        } catch (Exception e) {
            // 公交接口失败不致命：还有旧的地铁估算路径兜底
            log.debug("公交规划失败，改用估算：{} -> {} ({})", from.name(), to.name(), e.getMessage());
            transit = null;
        }

        if (transit != null && !transit.segments().isEmpty()) {
            Leg real = buildMetroLeg(from, to, transit, walkMinutes);
            if (real != null) {
                return real;
            }
        }
        return estimatedMetro(from, to, walkMinutes);
    }

    /**
     * 把高德的换乘方案转成 {@link Leg}，并算出上下车的最优出口。
     *
     * @return null 表示这个方案不该用（比步行慢 / 没有任何地铁段）
     */
    private Leg buildMetroLeg(PlannerPoi from, PlannerPoi to,
                              AmapClient.AmapTransit transit, int walkMinutes) {
        if (transit.minutes() >= walkMinutes) {
            return null;   // 公交比走路还慢，没必要坐
        }

        List<Leg.Ride> rides = new ArrayList<>();
        double[] firstBoardLocation = null;
        double[] lastAlightLocation = null;

        for (AmapClient.TransitSegment seg : transit.segments()) {
            for (AmapClient.TransitLine line : seg.lines()) {
                if (!line.isMetro()) {
                    continue;   // 只把地铁段当作"坐哪一路"，公交线路暂不展示
                }
                rides.add(new Leg.Ride(
                        line.name(),
                        line.fromStation(),
                        line.toStation(),
                        line.stopCount(),
                        line.minutes(),
                        line.startTime(),
                        fillEndTime(line)));
                if (firstBoardLocation == null) {
                    firstBoardLocation = line.fromStopLocation();
                }
                lastAlightLocation = line.toStopLocation();
            }
        }
        if (rides.isEmpty()) {
            return null;   // 没有地铁段，交给估算路径处理
        }

        Leg base = Leg.metro(transit.minutes(), transit.meters(),
                FareCalculator.fareByMeters(transit.meters()),
                lastDepartureFor(from, to, transit.minutes()));

        // 最优出口：上车站取"离起点最近"的出口，下车站取"离终点最近"的出口
        Leg.StationExit exit = bestExit(from, to, rides, firstBoardLocation, lastAlightLocation);
        return base.withRide(rides, exit);
    }

    /**
     * 选上下车的最优出口。
     *
     * <p>判定方式很直白：把站的周边出口全部搜出来，算每个出口到目标的直线距离，取最短。
     * 上车站要比的是<b>起点</b>（少走一点是一点），下车站要比的是<b>终点</b>。
     * 出口尺度只有几十米，直线排序与真实步行排序几乎总是一致，
     * 但省掉了"每个出口各调一次路径规划"的 N 倍请求量。
     */
    private Leg.StationExit bestExit(PlannerPoi from, PlannerPoi to, List<Leg.Ride> rides,
                                     double[] firstBoardLocation, double[] lastAlightLocation) {
        Leg.Ride first = rides.get(0);
        if (firstBoardLocation != null) {
            List<AmapClient.MetroExit> exits =
                    amapClient.metroExits(firstBoardLocation[0], firstBoardLocation[1], EXIT_RADIUS);
            if (!exits.isEmpty()) {
                // 出口列表已按"离站点"排序；这里要按"离起点"重排，所以自己再算一次
                AmapClient.MetroExit best = exits.stream()
                        .min(Comparator.comparingDouble(e -> AmapClient.haversineMeters(
                                from.lng(), from.lat(), e.lng(), e.lat())))
                        .orElse(null);
                if (best != null) {
                    return new Leg.StationExit(first.fromStation(), shortExitName(best.name()),
                            (int) Math.round(AmapClient.haversineMeters(
                                    from.lng(), from.lat(), best.lng(), best.lat())),
                            false);
                }
            }
            // 查不到出口就退回站名，并标记 guessed，前端显示为「站名（出口未知）」
            return new Leg.StationExit(first.fromStation(), null,
                    (int) Math.round(AmapClient.haversineMeters(
                            from.lng(), from.lat(),
                            firstBoardLocation[0], firstBoardLocation[1])),
                    true);
        }
        // 连站坐标都没有（缓存命中）——只报站名
        return new Leg.StationExit(first.fromStation(), null, 0, true);
    }

    /**
     * 高德有时对某些线路返回空的 {@code end_time}（实测 3 号线、8 号线都会出现空数组）。
     *
     * <p>末班车是**硬约束**，不能因为数据源缺字段就静默失效，
     * 所以这里回落到本地的 {@code metro_station} 站点表：
     * 按上车站坐标找 800 米内最晚的一班。
     *
     * <p>两边都没有就返回 null——上层 {@code TimelineSimulator} 会跳过这条校验，
     * 这是"宁可少拦一次，也不编造一个假时刻"的取舍。
     */
    private String fillEndTime(AmapClient.TransitLine line) {
        if (line.endTime() != null && !line.endTime().isBlank()) {
            return line.endTime();
        }
        double[] loc = line.fromStopLocation();
        if (loc == null) {
            return null;
        }
        LocalTime last = metroTimetable.lastTrainNear(loc[0], loc[1]);
        return last == null ? null : last.toString();
    }

    /**
     * 「广州塔地铁站A口」→「A口」。
     *
     * <p>站名在界面上已经单独显示，出口名再带上站名会重复成「广州塔地铁站A口 A口」。
     */
    static String shortExitName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return null;
        }
        java.util.regex.Matcher m =
                java.util.regex.Pattern.compile("([A-Za-z]\\d{0,2}\\s*口)\\s*$").matcher(fullName.trim());
        if (m.find()) {
            return m.group(1);
        }
        // 「广州塔地铁站出入口」这种没有编号的
        if (fullName.contains("出入口")) {
            return "出入口";
        }
        return fullName;
    }

    /** 旧的老路：直线距离 × 1.2 估地铁。公交接口不可用时用它兜底。 */
    private Leg estimatedMetro(PlannerPoi from, PlannerPoi to, int walkMinutes) {
        double straight = haversine(from, to);
        int metroMeters = (int) Math.round(straight * 1.2);
        int metroMinutes = Math.max(1, (int) Math.round(metroMeters / 583.0) + 8);
        if (metroMinutes >= walkMinutes) {
            return null;
        }
        int fare = FareCalculator.fareByMeters(metroMeters);
        LocalTime lastDeparture = lastDepartureFor(from, to, metroMinutes);
        return Leg.metro(metroMinutes, metroMeters, fare, lastDeparture);
    }

    /**
     * 缓存命中时补上换乘方案。
     *
     * <p>换乘方案与出口<b>不进缓存</b>（结构深、体积大，塞进逗号串会让缓存格式失控），
     * 所以命中缓存的地铁段是"光秃秃"的：虽然不影响任何约束计算，
     * 但前端会看不到坐哪一路。这里按需补一次，成本被 Caffeine 挡在内存层。
     *
     * <p>补齐失败时原样返回——展示信息缺了不影响行程正确性。
     */
    private Leg enrichIfNeeded(Leg leg, PlannerPoi from, PlannerPoi to) {
        if (!leg.isMetro() || leg.hasRideDetail()) {
            return leg;
        }
        try {
            AmapClient.AmapTransit transit =
                    amapClient.transit(from.lng(), from.lat(), to.lng(), to.lat(), null);
            if (transit == null || transit.segments().isEmpty()) {
                return leg;
            }
            List<Leg.Ride> rides = new ArrayList<>();
            double[] firstBoard = null;
            double[] lastAlight = null;
            for (AmapClient.TransitSegment seg : transit.segments()) {
                for (AmapClient.TransitLine line : seg.lines()) {
                    if (!line.isMetro()) {
                        continue;
                    }
                    rides.add(new Leg.Ride(line.name(), line.fromStation(), line.toStation(),
                            line.stopCount(), line.minutes(), line.startTime(), fillEndTime(line)));
                    if (firstBoard == null) {
                        firstBoard = line.fromStopLocation();
                    }
                    lastAlight = line.toStopLocation();
                }
            }
            if (rides.isEmpty()) {
                return leg;
            }
            return leg.withRide(rides, bestExit(from, to, rides, firstBoard, lastAlight));
        } catch (Exception e) {
            log.debug("补换乘方案失败（不致命）：{} -> {}", from.name(), to.name(), e);
            return leg;
        }
    }

    private double haversine(PlannerPoi a, PlannerPoi b) {
        return TravelMatrix.haversineMeters(a.lat(), a.lng(), b.lat(), b.lng());
    }

    /** 已降级次数（监控用）。 */
    public long degradedCount() {
        return degradedCount;
    }

    // ---------------- 缓存工具 ----------------

    private String cacheKey(PlannerPoi from, PlannerPoi to) {
        String raw = "%.6f,%.6f->%.6f,%.6f".formatted(
                from.lng(), from.lat(), to.lng(), to.lat());
        return "route:v2:" + md5(raw);
    }

    private Leg readRedis(String key) {
        try {
            String value = redis.opsForValue().get(key);
            if (value == null || value.isBlank()) {
                return null;
            }
            // 格式：minutes,meters,mode,fare,estimated[,lastDeparture]
            String[] p = value.split(",");
            if (p.length < 5) {
                return null;
            }
            // 老格式没有第 6 段，读出来是 null，会走下一轮回源补上（缓存 3 天自然淘汰）
            LocalTime lastDeparture = (p.length >= 6 && !p[5].isBlank() && !"null".equals(p[5]))
                    ? LocalTime.parse(p[5]) : null;
            // 换乘方案与出口不进缓存：它们是展示信息，且体积大、结构深，
            // 塞进逗号分隔串会让格式迅速失控。命中缓存时按需重新补（见 enrich）。
            return new Leg(
                    Integer.parseInt(p[0]),
                    Integer.parseInt(p[1]),
                    TransportMode.valueOf(p[2]),
                    Double.parseDouble(p[3]),
                    lastDeparture,
                    Boolean.parseBoolean(p[4]),
                    java.util.List.of(),
                    null);
        } catch (Exception e) {
            // Redis 不可用时不能影响主流程
            log.debug("读取 Redis 缓存失败（忽略）：{}", e.getMessage());
            return null;
        }
    }

    private void writeRedis(String key, Leg leg) {
        try {
            String value = "%d,%d,%s,%s,%s,%s".formatted(
                    leg.minutes(), leg.meters(), leg.mode().name(),
                    leg.fareYuan(), leg.estimated(),
                    leg.lastDeparture() == null ? "" : leg.lastDeparture());
            redis.opsForValue().set(key, value, REDIS_TTL.toSeconds(), TimeUnit.SECONDS);
        } catch (Exception e) {
            log.debug("写入 Redis 缓存失败（忽略）：{}", e.getMessage());
        }
    }

    static String md5(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            return HexFormat.of().formatHex(md.digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            // MD5 一定存在，兜底用 hashCode
            return Integer.toHexString(raw.hashCode());
        }
    }
}
