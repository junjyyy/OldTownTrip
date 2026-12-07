package com.oldtown.trip.infra.weather;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oldtown.trip.infra.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 天气客户端：主路径 Open-Meteo（无需 Key，稳定），备选广东应急气象。
 *
 * <p>需求书把 gd121 列为主路径，但那个接口需要申请 Key。
 * 本项目默认配 open-meteo（零配置即可跑通），把 {@code weather.provider} 改成
 * {@code gd121} 并填 {@code weather.gd121-key} 就切过去。
 *
 * <p><b>天气只作软约束</b>：拿不到就返回空列表，绝不让规划失败。
 */
@Component
public class WeatherClient {

    private static final Logger log = LoggerFactory.getLogger(WeatherClient.class);

    private final WeatherProperties props;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    private final AppProperties app;

    public WeatherClient(WeatherProperties props, ObjectMapper objectMapper, AppProperties app) {
        this.props = props;
        this.objectMapper = objectMapper;
        this.app = app;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(props.getConnectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(props.getReadTimeoutMs()));

        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /**
     * 查未来若干天天气。任何异常都吞掉并返回空列表（软约束）。
     *
     * @param startDate 起始日期
     * @param days      天数
     */
    public List<WeatherDaily> forecast(LocalDate startDate, int days) {
        if (app.isOffline()) {
            return List.of();
        }
        if (!props.isEnabled()) {
            return List.of();
        }
        try {
            List<WeatherDaily> result = switch (props.getProvider()) {
                case "gd121" -> gd121(startDate, days);
                default -> openMeteo(startDate, days);
            };
            return result;
        } catch (Exception e) {
            log.debug("天气查询失败（软约束，忽略）：{}", e.getMessage());
            // 主路径失败时用 open-meteo 兜底
            if (!"open-meteo".equals(props.getProvider())) {
                try {
                    return openMeteo(startDate, days);
                } catch (Exception ignored) {
                    return List.of();
                }
            }
            return List.of();
        }
    }

    /** Open-Meteo：免费、无需 Key 的全球天气 API。 */
    private List<WeatherDaily> openMeteo(LocalDate startDate, int days) throws Exception {
        // open-meteo 的 forecast_days 是"从今天起算几天"，不是"从 startDate 起算"。
        // 用户选了 11-24 出发时，若只请求 days+1=3 天，拿到的是 11-22~11-24，
        // 过滤掉 11-22/11-23 后就只剩一天 —— 第 2 天永远没有天气。
        // 所以这里要按"今天到出发日的间隔 + 行程天数"来请求。
        long offset = Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), startDate));
        int forecastDays = (int) Math.min(Math.max(offset + days, days), 16);

        String uri = UriComponentsBuilder.fromHttpUrl(props.getOpenMeteoBaseUrl() + "/v1/forecast")
                .queryParam("latitude", props.getLatitude())
                .queryParam("longitude", props.getLongitude())
                .queryParam("daily", "weather_code,precipitation_sum,temperature_2m_max,temperature_2m_min")
                .queryParam("timezone", "Asia/Shanghai")
                .queryParam("forecast_days", forecastDays)
                .build().toUriString();

        String body = restClient.get().uri(uri).retrieve().body(String.class);
        if (body == null || body.isBlank()) {
            return List.of();
        }
        JsonNode daily = objectMapper.readTree(body).path("daily");
        JsonNode times = daily.path("time");
        JsonNode codes = daily.path("weather_code");
        JsonNode rains = daily.path("precipitation_sum");
        JsonNode maxT = daily.path("temperature_2m_max");
        JsonNode minT = daily.path("temperature_2m_min");

        List<WeatherDaily> out = new ArrayList<>();
        for (int i = 0; i < times.size(); i++) {
            LocalDate d = LocalDate.parse(times.get(i).asText());
            if (d.isBefore(startDate)) {
                continue;
            }
            if (out.size() >= days) {
                break;
            }
            out.add(new WeatherDaily(
                    d,
                    weatherCodeText(codes.path(i).asInt(-1)),
                    rains.path(i).asDouble(0),
                    maxT.path(i).asDouble(0),
                    minT.path(i).asDouble(0),
                    "open-meteo"));
        }
        return out;
    }

    /**
     * 广东应急气象开放接口。
     *
     * <p>说明：该接口需要申请 Key，且不同版本路径不同。这里按公开文档的
     * {@code /api/weather/forecast} 形状实现；若你的 Key 对应别的路径，
     * 只需改这一个方法。
     */
    private List<WeatherDaily> gd121(LocalDate startDate, int days) throws Exception {
        if (props.getGd121Key() == null || props.getGd121Key().isBlank()) {
            throw new IllegalStateException("未配置 weather.gd121-key");
        }
        String uri = UriComponentsBuilder.fromHttpUrl(props.getGd121BaseUrl() + "/api/weather/forecast")
                .queryParam("cityCode", props.getCityCode())
                .queryParam("key", props.getGd121Key())
                .build().toUriString();

        String body = restClient.get().uri(uri).retrieve().body(String.class);
        if (body == null || body.isBlank()) {
            return List.of();
        }
        JsonNode root = objectMapper.readTree(body);
        JsonNode list = root.isArray() ? root : root.path("data");
        List<WeatherDaily> out = new ArrayList<>();
        for (JsonNode n : list) {
            LocalDate d = LocalDate.parse(n.path("date").asText());
            if (d.isBefore(startDate)) {
                continue;
            }
            if (out.size() >= days) {
                break;
            }
            out.add(new WeatherDaily(
                    d,
                    n.path("weather").asText("未知"),
                    n.path("rainfall").asDouble(0),
                    n.path("maxTemp").asDouble(0),
                    n.path("minTemp").asDouble(0),
                    "gd121"));
        }
        return out;
    }

    /** WMO 天气代码转中文。 */
    private String weatherCodeText(int code) {
        return switch (code) {
            case 0 -> "晴";
            case 1, 2 -> "多云";
            case 3 -> "阴";
            case 45, 48 -> "雾";
            case 51, 53, 55, 56, 57 -> "毛毛雨";
            case 61 -> "小雨";
            case 63 -> "中雨";
            case 65 -> "大雨";
            case 66, 67 -> "冻雨";
            case 71, 73, 75, 77 -> "雪";
            case 80, 81 -> "阵雨";
            case 82 -> "强阵雨";
            case 85, 86 -> "阵雪";
            case 95 -> "雷阵雨";
            case 96, 99 -> "雷阵雨伴冰雹";
            default -> "未知";
        };
    }
}
