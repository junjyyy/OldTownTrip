package com.oldtown.trip.plan;

import com.oldtown.trip.ai.AiCacheService;
import com.oldtown.trip.ai.AiService;
import com.oldtown.trip.ai.PreferenceConstraint;
import com.oldtown.trip.data.PoiIds;
import com.oldtown.trip.data.PoiRepository;
import com.oldtown.trip.infra.routing.CachedTravelMatrix;
import com.oldtown.trip.infra.weather.WeatherClient;
import com.oldtown.trip.infra.weather.WeatherDaily;
import com.oldtown.trip.planner.core.ItineraryAssembler;
import com.oldtown.trip.planner.core.TspTwSolver;
import com.oldtown.trip.planner.model.Itinerary;
import com.oldtown.trip.planner.model.PlanMetrics;
import com.oldtown.trip.planner.model.PlannerPoi;
import com.oldtown.trip.planner.model.TripRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 规划服务：把"请求 → 数据 → 算法 → 结果"串起来。
 *
 * <p>这是全系统唯一编排整体流程的地方，其余类都只管自己那一层。
 * 想看懂系统怎么跑，从 {@link #plan(PlanCommand)} 读起。
 */
@Service
public class PlanService {

    private static final Logger log = LoggerFactory.getLogger(PlanService.class);

    private final PoiRepository repository;
    private final CachedTravelMatrix matrix;
    private final WeatherClient weatherClient;
    private final AiService aiService;
    private final AiCacheService aiCache;

    public PlanService(PoiRepository repository,
                       CachedTravelMatrix matrix,
                       WeatherClient weatherClient,
                       AiService aiService,
                       AiCacheService aiCache) {
        this.repository = repository;
        this.matrix = matrix;
        this.weatherClient = weatherClient;
        this.aiService = aiService;
        this.aiCache = aiCache;
    }

    /**
     * 执行一次完整规划。
     *
     * @param cmd 规划命令（可直接来自 HTTP 或实验脚本）
     */
    public PlanOutcome plan(PlanCommand cmd) {
        long start = System.currentTimeMillis();

        // ---- ① 偏好解析（AI，可降级） ----
        PreferenceConstraint preference = resolvePreference(cmd);

        // ---- ② 组装 TripRequest ----
        TripRequest request = buildRequest(cmd, preference);

        // ---- ③ 取数据 ----
        PlannerPoi hotel = resolveHotel(cmd, request);
        List<PlannerPoi> attractions = repository.allAttractions();
        List<PlannerPoi> restaurants = repository.allRestaurants();

        // ---- ④ 天气（软约束，拿不到就跳过） ----
        ItineraryAssembler.WeatherBrief weather = resolveWeather(request);

        // ---- ⑤ 分层求解 ----
        Set<String> preferred = new HashSet<>(request.tags());
        if (preference.preferIndoor() && !preferred.contains("室内")) {
            preferred.add("室内");
        }
        TspTwSolver.PreferenceWeights weights =
                new TspTwSolver.PreferenceWeights(preferred, preference.lowWalking() ? 8 : 20);

        ItineraryAssembler assembler = new ItineraryAssembler(matrix, weights);
        Itinerary itinerary = assembler.assemble(request, hotel, attractions, restaurants, weather);

        long elapsed = System.currentTimeMillis() - start;
        PlanMetrics metrics = assembler.measure(itinerary, request, elapsed, 0);

        // ---- ⑥ 冲突解释（AI，可降级） ----
        String conflictExplanation = null;
        if (!itinerary.feasible() && !itinerary.days().isEmpty()) {
            var firstBad = itinerary.days().stream()
                    .filter(d -> !d.feasible())
                    .findFirst();
            if (firstBad.isPresent()) {
                var day = firstBad.get();
                String reason = day.violations().isEmpty() ? "行程不可行" : day.violations().get(0);
                conflictExplanation = aiService.explainConflict(new AiService.ConflictContext(
                        reason, day.dayIndex(),
                        day.stops().stream().map(s -> s.poi().name()).toList(),
                        List.of("减少景点", "延长当日时间", "改用打车")));
                log.debug("冲突解释：{}", conflictExplanation);
            }
        }

        return new PlanOutcome(itinerary, metrics, preference, weather,
                aiService.providerName(), conflictExplanation);
    }

    /** 只解析偏好，不排线（前端"预览我理解到了什么"用）。 */
    public PreferenceConstraint parseOnly(String text) {
        return aiCache.parseWithCache(aiService, text);
    }

    /** 暴露当前生效的 AI 实现，供"解释冲突"接口使用。 */
    public AiService aiService() {
        return aiService;
    }

    private PreferenceConstraint resolvePreference(PlanCommand cmd) {
        if (cmd.naturalLanguage() != null && !cmd.naturalLanguage().isBlank()) {
            return aiCache.parseWithCache(aiService, cmd.naturalLanguage());
        }
        return new PreferenceConstraint(
                cmd.tags() == null ? List.of() : cmd.tags(),
                cmd.companion() == null ? "朋友" : cmd.companion(),
                false, false, null, cmd.days(), "直接使用表单参数");
    }

    private TripRequest buildRequest(PlanCommand cmd, PreferenceConstraint pref) {
        int days = cmd.days() != null ? cmd.days()
                : pref.days() != null ? pref.days() : 1;
        // 需求书用例只到两日游；AI 可能从"三天"这类输入推断出 3，这里必须钳住，
        // 否则越界到 TripRequest 会抛异常，用户只看到 500。
        days = Math.max(TripRequest.MIN_DAYS, Math.min(TripRequest.MAX_DAYS, days));

        List<String> tags = (cmd.tags() != null && !cmd.tags().isEmpty())
                ? cmd.tags()
                : pref.tags();

        double budget = cmd.budget() != null ? cmd.budget()
                : pref.budgetPerPerson() != null ? pref.budgetPerPerson() * Math.max(1, days) : 0;

        LocalTime start = cmd.dailyStart() != null ? cmd.dailyStart() : LocalTime.of(9, 0);
        LocalTime end = cmd.dailyEnd() != null ? cmd.dailyEnd() : LocalTime.of(19, 0);
        int maxDaily = cmd.maxDailyMinutes() != null ? cmd.maxDailyMinutes()
                : (int) java.time.Duration.between(start, end).toMinutes();

        return new TripRequest(days,
                cmd.startDate() != null ? cmd.startDate() : LocalDate.now().plusDays(1),
                start, end,
                cmd.dailyStartList() == null ? List.of() : cmd.dailyStartList(),
                cmd.dailyEndList() == null ? List.of() : cmd.dailyEndList(),
                maxDaily, budget,
                cmd.companion() != null ? cmd.companion() : pref.companion(),
                tags,
                cmd.hotelId() != null ? cmd.hotelId() : 1L,
                cmd.attractionTags() == null ? List.of() : cmd.attractionTags());
    }

    /**
     * 确定当天的 Depot。
     *
     * <p>两种来源：
     * <ul>
     *   <li>前端选了高德搜到的酒店 → 用传来的坐标造一个临时 Depot，不进数据库；</li>
     *   <li>否则按数据库主键取预置酒店。</li>
     * </ul>
     * 自定义 Depot 的 id 由 {@code PoiIds.custom(lng, lat)} 生成，同坐标永远同 id，
     * 这样 CachedTravelMatrix 的缓存和"是否同一个点"的判断都不会失效。
     */
    private PlannerPoi resolveHotel(PlanCommand cmd, TripRequest request) {
        if (cmd.hasCustomHotel()) {
            String name = cmd.hotelName() == null || cmd.hotelName().isBlank()
                    ? "自定义出发点" : cmd.hotelName();
            log.debug("使用自定义 Depot：{}（{},{}）", name, cmd.hotelLng(), cmd.hotelLat());
            return PlannerPoi.depot(
                    PoiIds.custom(cmd.hotelLng(), cmd.hotelLat()),
                    name, cmd.hotelLng(), cmd.hotelLat());
        }
        return repository.hotelAsDepot(request.hotelId());
    }

    /**
     * 取天气——<b>按天保留，不汇总</b>。
     *
     * <p>早先这里把多天平均成一个数再传给上层，结果是两天行程里只有一天下雨，
     * 也会提示"当日降雨 X mm"，用户看不出是哪一天。现在逐天返回，
     * 由 {@link ItineraryAssembler} 按天生成建议、按天给景点打标注。
     */
    private ItineraryAssembler.WeatherBrief resolveWeather(TripRequest request) {
        try {
            List<WeatherDaily> forecast = weatherClient.forecast(request.startDate(), request.days());
            if (forecast.isEmpty()) {
                return ItineraryAssembler.WeatherBrief.empty();
            }
            List<ItineraryAssembler.WeatherBrief.DayWeather> days = new ArrayList<>();
            for (WeatherDaily d : forecast) {
                days.add(new ItineraryAssembler.WeatherBrief.DayWeather(
                        d.date(), d.text(), d.rainMm(), d.maxTempC()));
            }
            return new ItineraryAssembler.WeatherBrief(days);
        } catch (Exception e) {
            log.debug("天气不可用（软约束，忽略）：{}", e.getMessage());
            return ItineraryAssembler.WeatherBrief.empty();
        }
    }
}
