package com.oldtown.trip.api;

import com.oldtown.trip.common.ApiResponse;
import com.oldtown.trip.infra.amap.AmapClient;
import com.oldtown.trip.infra.amap.AmapPoi;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 高德 POI 相关接口。阶段 0 用来验证 Key 与网络通路。
 */
@Validated
@RestController
@RequestMapping("/api/amap")
public class AmapController {

    private final AmapClient amapClient;

    public AmapController(AmapClient amapClient) {
        this.amapClient = amapClient;
    }

    /**
     * 示例：GET /api/amap/poi?keyword=陈家祠&adcode=440103&limit=5
     */
    @GetMapping("/poi")
    public ApiResponse<List<AmapPoi>> searchPoi(
            @RequestParam String keyword,
            @RequestParam(required = false) String adcode,
            @RequestParam(required = false) String types,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int limit) {
        return ApiResponse.ok(amapClient.searchText(keyword, adcode, types, limit));
    }
}
