package com.oldtown.trip.api;

import com.oldtown.trip.common.ApiResponse;
import com.oldtown.trip.infra.amap.AmapProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 健康检查。阶段 0 的验收点之一：能起来 + 能看出 Key 配没配。
 */
@RestController
@RequestMapping("/api")
public class HealthController {

    private final AmapProperties amapProperties;

    public HealthController(AmapProperties amapProperties) {
        this.amapProperties = amapProperties;
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("time", LocalDateTime.now().toString());
        body.put("amapKeyConfigured", amapProperties.hasKey());
        return ApiResponse.ok(body);
    }
}
