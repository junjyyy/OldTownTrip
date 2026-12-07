package com.oldtown.trip.api;

import com.oldtown.trip.ai.AiCacheService;
import com.oldtown.trip.ai.AiProperties;
import com.oldtown.trip.ai.AiService;
import com.oldtown.trip.ai.llm.AbstractLlmAiService;
import com.oldtown.trip.common.ApiResponse;
import com.oldtown.trip.infra.AppProperties;
import com.oldtown.trip.infra.amap.AmapClient;
import com.oldtown.trip.infra.amap.AmapPoi;
import com.oldtown.trip.infra.amap.AmapProperties;
import com.oldtown.trip.infra.routing.CachedTravelMatrix;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 运维/管理接口：健康检查、缓存管理、运行时开关。
 *
 * <p>答辩时的"现场演示"全靠这几个：
 * <ul>
 *   <li>{@code GET /api/admin/health} —— 看各外部依赖是否配好</li>
 *   <li>{@code POST /api/admin/cache/ai/clear} —— 清缓存重放</li>
 *   <li>{@code GET /api/admin/amap/probe} —— 单发一次高德请求，验证 Key 可用</li>
 * </ul>
 *
 * <p><b>两个字段刻意分开报告</b>：
 * {@code aiProviderConfigured} 是配置里写的（例如 deepseek），
 * {@code aiProviderEffective} 是实际生效的（没 Key 时会是 rule-based）。
 * 答辩被问"你现在真的在调大模型吗"，看后者。
 */
@Tag(name = "运维", description = "健康检查与缓存管理")
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AmapClient amapClient;
    private final AmapProperties amapProperties;
    private final AiProperties aiProperties;
    private final AiService aiService;
    private final AiCacheService aiCacheService;
    private final CachedTravelMatrix travelMatrix;
    private final AppProperties appProperties;

    public AdminController(AmapClient amapClient,
                           AmapProperties amapProperties,
                           AiProperties aiProperties,
                           AiService aiService,
                           AiCacheService aiCacheService,
                           CachedTravelMatrix travelMatrix,
                           AppProperties appProperties) {
        this.amapClient = amapClient;
        this.amapProperties = amapProperties;
        this.aiProperties = aiProperties;
        this.aiService = aiService;
        this.aiCacheService = aiCacheService;
        this.travelMatrix = travelMatrix;
        this.appProperties = appProperties;
    }

    @Operation(summary = "依赖健康状态")
    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        boolean amapConfigured = amapProperties.hasKey();
        String effective = aiService.providerName();
        String configured = aiProperties.getProvider();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("backend", "UP");
        body.put("amapConfigured", amapConfigured);
        body.put("aiProviderConfigured", configured);
        body.put("aiProviderEffective", effective);
        // 配置说要走大模型、实际却跑规则引擎 = 正在降级，前端可以直接亮红点
        boolean wantsLlm = configured != null && !"rule".equalsIgnoreCase(configured.trim());
        body.put("aiDegraded", wantsLlm && "rule-based".equals(effective));
        body.put("aiCacheEnabled", aiProperties.isCacheEnabled());
        body.put("routeDegradedCount", travelMatrix.degradedCount());
        // 数据质量指标：高德 business 字段缺失率（0~1 小数）
        body.put("amapBusinessMissingRate", amapClient.businessMissingRate());
        // 数据质量指标：大模型降级到规则引擎的累计次数
        body.put("aiDegradedCount", AbstractLlmAiService.degradedCount());
        // 运行时开关
        body.put("offline", appProperties.isOffline());
        body.put("time", LocalDateTime.now().toString());
        return ApiResponse.ok(body);
    }

    @Operation(summary = "清空 AI 偏好解析缓存")
    @PostMapping("/cache/ai/clear")
    public ApiResponse<Map<String, Object>> clearAiCache() {
        long removed = aiCacheService.clear();
        return ApiResponse.ok(Map.of("removed", removed));
    }

    @Operation(summary = "测试高德 POI 搜索（单发一次，用于验证 Key）")
    @GetMapping("/amap/probe")
    public ApiResponse<List<AmapPoi>> probeAmap(
            @RequestParam(defaultValue = "陈家祠") String keyword) {
        return ApiResponse.ok(amapClient.searchText(keyword, null, null, 3));
    }
}
