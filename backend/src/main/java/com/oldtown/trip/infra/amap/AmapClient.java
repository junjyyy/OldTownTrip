package com.oldtown.trip.infra.amap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oldtown.trip.common.BizException;
import com.oldtown.trip.infra.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 高德 Web 服务 API 客户端。
 *
 * <p>只封装本项目真正用到的三个接口：
 * <ul>
 *   <li>{@code /v3/place/text} —— 关键字搜索（阶段 0 已通）</li>
 *   <li>{@code /v3/place/around} —— 周边搜索（餐厅顺路检索用）</li>
 *   <li>{@code /v3/direction/walking} —— 步行路径规划</li>
 *   <li>{@code /v3/direction/transit/integrated} —— 公交/地铁换乘方案</li>
 * </ul>
 *
 * <h3>踩过的坑（都已在代码里处理）</h3>
 * <ol>
 *   <li>高德返回的 <b>所有数值都是字符串</b>，空值是 <b>空数组 {@code []}</b> 而不是 null；</li>
 *   <li>{@code place/detail} 默认不返回 {@code rating} 与 {@code cost}，
 *       必须显式传 {@code show_fields=business}；</li>
 *   <li>坐标系是 <b>GCJ-02</b>，不能用 WGS-84 的坐标直接比；</li>
 *   <li>错误码 10003 是配额超限、10004 是 QPS 超限，要分开提示（一个该等明天，一个该等几秒）。</li>
 * </ol>
 */
@Component
public class AmapClient {

    private static final Logger log = LoggerFactory.getLogger(AmapClient.class);

    private static final String STATUS_OK = "1";
    private static final String STATUS_QUOTA = "10003";
    private static final String STATUS_QPS = "10004";

    private final AmapProperties props;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    private final AppProperties app;

    /** 已解析的 POI 总数（数据质量监控：rating/cost/star 三字段全空的占比）。 */
    private final AtomicLong totalPoi = new AtomicLong();
    /** 其中 rating、cost、star 三个业务字段全部为 null 的数量。 */
    private final AtomicLong businessMissing = new AtomicLong();

    public AmapClient(AmapProperties props, ObjectMapper objectMapper, AppProperties app) {
        this.props = props;
        this.objectMapper = objectMapper;
        this.app = app;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(props.getConnectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(props.getReadTimeoutMs()));

        this.restClient = RestClient.builder()
                .baseUrl(props.getBaseUrl())
                .requestFactory(factory)
                .build();
    }

    // ==================== POI 搜索 ====================

    /**
     * 关键字搜索 POI。
     *
     * @param keywords 关键字，如"陈家祠"
     * @param adcode   行政区划代码，null 用默认（440100 广州）
     * @param types    高德 POI 分类码，可为 null
     * @param limit    期望返回条数，内部按 25/页翻页，最多 4 页
     */
    public List<AmapPoi> searchText(String keywords, String adcode, String types, int limit) {
        if (skipNetwork()) {
            return List.of();
        }
        requireKey();

        List<AmapPoi> out = new ArrayList<>();
        int pageSize = Math.min(Math.max(limit, 1), 25);
        int maxPages = Math.min(4, (int) Math.ceil((double) limit / pageSize));

        for (int page = 1; page <= maxPages && out.size() < limit; page++) {
            String uri = UriComponentsBuilder.fromPath("/v3/place/text")
                    .queryParam("key", props.getKey())
                    .queryParam("keywords", keywords)
                    .queryParams(typedParams(types))
                    .queryParam("city", adcode == null || adcode.isBlank() ? props.getDefaultAdcode() : adcode)
                    .queryParam("citylimit", "true")
                    .queryParam("offset", pageSize)
                    .queryParam("page", page)
                    .queryParam("extensions", "all")
                    // 关键：不传 show_fields=business 就拿不到 rating / cost
                    .queryParam("show_fields", "business")
                    .build().toUriString();

            JsonNode root = get(uri);
            for (JsonNode node : root.path("pois")) {
                AmapPoi poi = toPoi(node);
                if (poi != null) {
                    out.add(poi);
                }
                if (out.size() >= limit) {
                    break;
                }
            }
            // 返回条数不足一页，说明没有更多了
            if (root.path("pois").size() < pageSize) {
                break;
            }
        }
        return out;
    }

    /**
     * 周边搜索（餐厅顺路检索）。
     *
     * @param lng    中心点经度
     * @param lat    中心点纬度
     * @param radius 半径（米），最大 50000
     * @param types  分类码，如 "050000"（餐饮服务）
     */
    public List<AmapPoi> searchAround(double lng, double lat, int radius, String types, int limit) {
        if (skipNetwork()) {
            return List.of();
        }
        requireKey();

        String uri = UriComponentsBuilder.fromPath("/v3/place/around")
                .queryParam("key", props.getKey())
                .queryParam("location", "%.6f,%.6f".formatted(lng, lat))
                .queryParam("radius", Math.min(radius, 50000))
                .queryParams(typedParams(types))
                .queryParam("offset", Math.min(limit, 25))
                .queryParam("page", 1)
                .queryParam("extensions", "all")
                .queryParam("show_fields", "business")
                .build().toUriString();

        JsonNode root = get(uri);
        List<AmapPoi> out = new ArrayList<>();
        for (JsonNode node : root.path("pois")) {
            AmapPoi poi = toPoi(node);
            if (poi != null && out.size() < limit) {
                out.add(poi);
            }
        }
        return out;
    }

    // ==================== 路径规划 ====================

    /**
     * 步行路径规划。
     *
     * @return 一段步行，距离为米、耗时按秒换算成分钟
     */
    public AmapRoute walking(double fromLng, double fromLat, double toLng, double toLat) {
        if (skipNetwork()) {
            throw new BizException(503, "离线模式下不提供步行路径");
        }
        requireKey();

        String uri = UriComponentsBuilder.fromPath("/v3/direction/walking")
                .queryParam("key", props.getKey())
                .queryParam("origin", "%.6f,%.6f".formatted(fromLng, fromLat))
                .queryParam("destination", "%.6f,%.6f".formatted(toLng, toLat))
                .build().toUriString();

        JsonNode root = get(uri);
        JsonNode path = root.path("route").path("paths").path(0);
        if (path.isMissingNode()) {
            throw new BizException(502, "高德未返回步行路径");
        }
        int meters = path.path("distance").asInt(0);
        int seconds = path.path("duration").asInt(0);
        return new AmapRoute(meters, Math.max(1, (int) Math.round(seconds / 60.0)));
    }

    /**
     * 公交/地铁换乘路径规划。
     *
     * <p>这是"坐哪一路地铁"的数据来源。高德返回的 {@code transits} 是多个候选方案，
     * 每个方案里 {@code segments} 按顺序排列，每段要么是 {@code walking}、要么是 {@code bus}。
     * {@code bus.buslines[0].name} 形如 {@code 地铁1号线(西塱--广州东站)}，
     * {@code departure_stop.name} / {@code arrival_stop.name} 是上下车站。
     *
     * <p><b>取哪个方案</b>：高德按自己的推荐排序返回，这里取第一个——
     * 它是综合耗时/换乘次数/步行距离的最佳解，比自己再写一套打分更靠谱。
     *
     * @return 最佳方案；没有任何公交方案时返回 {@code null}（此时调用方应退回步行）
     */
    public AmapTransit transit(double fromLng, double fromLat, double toLng, double toLat,
                               String city) {
        if (skipNetwork()) {
            return null;
        }
        requireKey();

        String uri = UriComponentsBuilder.fromPath("/v3/direction/transit/integrated")
                .queryParam("key", props.getKey())
                .queryParam("origin", "%.6f,%.6f".formatted(fromLng, fromLat))
                .queryParam("destination", "%.6f,%.6f".formatted(toLng, toLat))
                .queryParam("city", city == null || city.isBlank() ? props.getDefaultAdcode() : city)
                .queryParam("strategy", "0")
                .queryParam("nightflag", "0")
                .build().toUriString();

        JsonNode root = get(uri);
        JsonNode transits = root.path("route").path("transits");
        if (!transits.isArray() || transits.isEmpty()) {
            return null;
        }
        JsonNode best = transits.path(0);

        List<TransitSegment> segments = new ArrayList<>();
        for (JsonNode seg : best.path("segments")) {
            JsonNode walk = seg.path("walking");
            int walkMeters = walk.path("distance").asInt(0);
            int walkSeconds = walk.path("duration").asInt(0);
            List<TransitLine> lines = new ArrayList<>();
            for (JsonNode bl : seg.path("bus").path("buslines")) {
                lines.add(new TransitLine(
                        text(bl, "name"),
                        text(bl.path("departure_stop"), "name"),
                        text(bl.path("arrival_stop"), "name"),
                        // 高德的 via_num 是「途经站数」（不含上车站），
                        // 所以乘坐站数要 +1：via_num=0 表示坐 1 站。
                        bl.path("via_num").asInt(0) + 1,
                        (int) Math.round(bl.path("duration").asInt(0) / 60.0),
                        text(bl, "type"),
                        normalizeClock(text(bl, "start_time")),
                        normalizeClock(text(bl, "end_time")),
                        // 出口就在上/下车站坐标附近，先记下站坐标供最优出口计算
                        stopLocation(bl.path("departure_stop")),
                        stopLocation(bl.path("arrival_stop"))));
            }
            segments.add(new TransitSegment(walkMeters, walkSeconds, lines));
        }

        int meters = firstInt(best, "distance", root.path("route").path("distance").asInt(0));
        int minutes = (int) Math.round(firstInt(best, "duration", 0) / 60.0);
        return new AmapTransit(meters, Math.max(1, minutes), segments);
    }

    /**
     * 查某个坐标周边的地铁出口。
     *
     * <p>高德的 typecode：{@code 150500} = 地铁站，{@code 150501} = 该站的<b>出入口</b>。
     * 出口是以独立 POI 形式存在的（如「广州塔地铁站A口」），
     * 所以先按坐标周边搜 150501，再按直线距离从近到远排。
     *
     * @param radius 搜索半径（米），建议 400~800
     * @return 出口列表，按距中心点由近到远；查不到返回空列表
     */
    public List<MetroExit> metroExits(double lng, double lat, int radius) {
        requireKey();
        try {
            List<AmapPoi> pois = searchAround(lng, lat, Math.min(Math.max(radius, 100), 5000),
                    TYPECODE_METRO_EXIT, 10);
            List<MetroExit> out = new ArrayList<>();
            for (AmapPoi p : pois) {
                out.add(new MetroExit(p.name(), p.lng(), p.lat(),
                        (int) Math.round(haversineMeters(lng, lat, p.lng(), p.lat()))));
            }
            out.sort(java.util.Comparator.comparingInt(MetroExit::distanceMeters));
            return out;
        } catch (Exception e) {
            // 出口只是"锦上添花"的展示信息，查不到不该影响行程生成
            log.debug("地铁出口查询失败（不致命）：{}", e.getMessage());
            return List.of();
        }
    }

    /** 高德地铁出入口的 typecode。 */
    private static final String TYPECODE_METRO_EXIT = "150501";

    /** 两点直线距离（米）。出口只有几十米尺度，直线足够用来排序。 */
    public static double haversineMeters(double lng1, double lat1, double lng2, double lat2) {
        final double r = 6371000;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /** 高德的时刻是 {@code 0600} / {@code 2255} 这种四位数字符串，也可能是空数组。 */
    private static String normalizeClock(String raw) {
        if (raw == null || raw.isBlank() || "[]".equals(raw)) {
            return null;
        }
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.length() != 4 && digits.length() != 3) {
            return raw;
        }
        if (digits.length() == 3) {
            digits = "0" + digits;
        }
        return digits.substring(0, 2) + ":" + digits.substring(2);
    }

    /** 站点的 location 是 "lng,lat" 字符串。非静态：要复用实例方法 {@link #text}。 */
    private double[] stopLocation(JsonNode stop) {
        String loc = text(stop, "location");
        if (loc == null) {
            return null;
        }
        String[] parts = loc.split(",");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new double[]{Double.parseDouble(parts[0]), Double.parseDouble(parts[1])};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int firstInt(JsonNode node, String field, int fallback) {
        JsonNode v = node.path(field);
        if (v.isMissingNode() || v.isNull()) {
            return fallback;
        }
        if (v.isNumber()) {
            return v.asInt();
        }
        try {
            return (int) Double.parseDouble(v.asText());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // ==================== 内部 ====================

    private void requireKey() {
        if (!props.hasKey()) {
            throw new BizException(500,
                    "未配置高德 Web 服务 Key。请设置环境变量 AMAP_WEB_KEY，"
                            + "或在 backend/src/main/resources/application-local.yml 里配置 amap.key");
        }
    }

    /** 离线模式：不碰高德网络接口，直接短路（空结果 / 抛明确提示）。 */
    private boolean skipNetwork() {
        return app.isOffline();
    }

    private JsonNode get(String uri) {
        String body;
        try {
            body = restClient.get().uri(uri).retrieve().body(String.class);
        } catch (RestClientException e) {
            log.warn("高德请求失败 uri={} err={}", uri.replaceAll("key=[^&]+", "key=***"), e.getMessage());
            throw new BizException(502, "调用高德接口失败：" + e.getMessage());
        }
        if (body == null || body.isBlank()) {
            throw new BizException(502, "高德返回空响应");
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            String status = root.path("status").asText();
            if (STATUS_OK.equals(status)) {
                return root;
            }
            String info = root.path("info").asText();
            String code = root.path("infocode").asText();
            if (STATUS_QUOTA.equals(code)) {
                throw new BizException(503, "高德配额已用尽（10003），请明天再试或更换 Key");
            }
            if (STATUS_QPS.equals(code)) {
                throw new BizException(503, "高德 QPS 超限（10004），请稍后重试");
            }
            throw new BizException(502, "高德返回错误：%s（%s）".formatted(info, code));
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(502, "解析高德响应失败：" + e.getMessage());
        }
    }

    private AmapPoi toPoi(JsonNode node) {
        String location = text(node, "location");
        if (location == null || !location.contains(",")) {
            return null;
        }
        String[] parts = location.split(",");
        double lng;
        double lat;
        try {
            lng = Double.parseDouble(parts[0]);
            lat = Double.parseDouble(parts[1]);
        } catch (NumberFormatException e) {
            return null;
        }

        // 高德的评分/消费/星级都在 biz_ext 里，不是 business。
        // 曾经写成 business 导致 rating 与 cost 恒为 null，且没有任何报错——
        // 因为 JsonNode.path() 找不到字段时返回 MissingNode，text() 安静地返回 null。
        JsonNode ext = bizExt(node);

        Double rating = number(ext, "rating");
        Double cost = number(ext, "cost");
        Integer star = integer(ext, "star");

        // 数据质量监控：这三个业务字段全缺，说明这条 POI 没有可用的评分/消费信息，
        // 下游"按口碑排序 / 按预算筛选"将退化为不可用。
        totalPoi.incrementAndGet();
        if (rating == null && cost == null && star == null) {
            businessMissing.incrementAndGet();
        }

        return new AmapPoi(
                text(node, "id"),
                text(node, "name"),
                text(node, "type"),
                text(node, "typecode"),
                text(node, "address"),
                text(node, "adname"),
                text(node, "tel"),
                lng, lat,
                rating, cost, star);
    }

    /**
     * 业务字段缺失率：已解析 POI 里 rating/cost/star 三字段全为 null 的占比。
     *
     * @return 0~1 之间的小数；尚无任何 POI 时返回 0
     */
    public double businessMissingRate() {
        long total = totalPoi.get();
        return total == 0 ? 0.0 : (double) businessMissing.get() / total;
    }

    /**
     * 取 biz_ext 节点。
     *
     * <p>兼容两种写法：多数接口给 {@code biz_ext}，个别老接口给 {@code business}。
     * 两个都缺时返回 MissingNode，下游 {@code text()} 一律返回 null。
     */
    private static JsonNode bizExt(JsonNode node) {
        JsonNode ext = node.path("biz_ext");
        if (ext.isObject()) {
            return ext;
        }
        JsonNode legacy = node.path("business");
        return legacy.isObject() ? legacy : ext;
    }

    /**
     * 读字符串字段，处理高德的"空值是空数组"怪癖。
     */
    private String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        if (v.isMissingNode() || v.isNull()) {
            return null;
        }
        if (v.isArray()) {
            if (v.isEmpty()) {
                return null;
            }
            String s = v.get(0).asText();
            return s.isBlank() ? null : s;
        }
        String s = v.asText();
        return s.isBlank() ? null : s;
    }

    private Double number(JsonNode node, String field) {
        String s = text(node, field);
        if (s == null) {
            return null;
        }
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Integer integer(JsonNode node, String field) {
        String s = text(node, field);
        if (s == null) {
            return null;
        }
        try {
            return (int) Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String opt(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * types 参数可能为空，而 {@code UriComponentsBuilder} 的
     * {@code queryParamIfPresent} 只接受 {@code Optional}。
     * 这里统一转成"要么带一个值、要么空"的参数表，两个调用点共用。
     */
    private static org.springframework.util.MultiValueMap<String, String> typedParams(String types) {
        org.springframework.util.LinkedMultiValueMap<String, String> map =
                new org.springframework.util.LinkedMultiValueMap<>();
        if (types != null && !types.isBlank()) {
            map.add("types", types);
        }
        return map;
    }

    /** 一段高德路径规划结果。 */
    public record AmapRoute(int meters, int minutes) {
    }

    /**
     * 一个公交/地铁换乘方案。
     *
     * @param meters   总距离
     * @param minutes  总耗时（含步行、候车）
     * @param segments 按顺序排列的若干段
     */
    public record AmapTransit(int meters, int minutes, List<TransitSegment> segments) {
    }

    /**
     * 换乘方案中的一段：要么纯步行，要么步行到站 + 坐车。
     *
     * @param walkMeters  这一段里的步行距离
     * @param walkSeconds 这一段里的步行耗时
     * @param lines       这一段坐的车（通常 1 条，换乘站会有多个备选）
     */
    public record TransitSegment(int walkMeters, int walkSeconds, List<TransitLine> lines) {
    }

    /**
     * 一条具体的乘车线路。
     *
     * @param name        线路名，如「地铁1号线(西塱--广州东站)」
     * @param fromStation 上车站名
     * @param toStation   下车站名
     * @param stopCount   乘坐站数（高德 via_num 是途经站数，已 +1 换算）
     * @param minutes     车上耗时
     * @param type        线路类型，如「地铁线路」
     * @param startTime   首班车，如「06:00」
     * @param endTime     末班车，如「22:55」
     * @param fromStopLocation 上车站坐标 {lng, lat}，可能为 null
     * @param toStopLocation   下车站坐标 {lng, lat}，可能为 null
     */
    public record TransitLine(String name, String fromStation, String toStation, int stopCount,
                              int minutes, String type, String startTime, String endTime,
                              double[] fromStopLocation, double[] toStopLocation) {

        /** 是不是地铁（高德 type 为「地铁线路」）。 */
        public boolean isMetro() {
            return type != null && type.contains("地铁");
        }
    }

    /**
     * 一个地铁出口。
     *
     * @param name           出口名，如「广州塔地铁站A口」
     * @param lng            经度
     * @param lat            纬度
     * @param distanceMeters 距搜索中心点的直线距离
     */
    public record MetroExit(String name, double lng, double lat, int distanceMeters) {
    }
}
