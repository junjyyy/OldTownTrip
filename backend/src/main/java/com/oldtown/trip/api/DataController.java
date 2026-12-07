package com.oldtown.trip.api;

import com.oldtown.trip.common.ApiResponse;
import com.oldtown.trip.data.PoiRepository;
import com.oldtown.trip.data.entity.Hotel;
import com.oldtown.trip.data.entity.MetroStation;
import com.oldtown.trip.data.entity.TestCase;
import com.oldtown.trip.planner.model.PlannerPoi;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 数据查询接口：给前端表格和管理页用。
 */
@Tag(name = "静态数据", description = "景点 / 餐厅 / 酒店 / 用例 / 地铁首末班车")
@RestController
@RequestMapping("/api/data")
public class DataController {

    private final PoiRepository repository;

    public DataController(PoiRepository repository) {
        this.repository = repository;
    }

    @Operation(summary = "景点列表")
    @GetMapping("/attractions")
    public ApiResponse<List<PlannerPoi>> attractions(
            @RequestParam(required = false) String category) {
        return ApiResponse.ok(repository.attractionsByCategory(category));
    }

    @Operation(summary = "餐厅列表")
    @GetMapping("/restaurants")
    public ApiResponse<List<PlannerPoi>> restaurants() {
        return ApiResponse.ok(repository.allRestaurants());
    }

    @Operation(summary = "酒店列表")
    @GetMapping("/hotels")
    public ApiResponse<List<Hotel>> hotels() {
        return ApiResponse.ok(repository.allHotels());
    }

    @Operation(summary = "实验用例列表")
    @GetMapping("/test-cases")
    public ApiResponse<List<TestCase>> testCases() {
        return ApiResponse.ok(repository.allTestCases());
    }

    @Operation(summary = "地铁首末班车")
    @GetMapping("/metro")
    public ApiResponse<List<MetroStation>> metro() {
        return ApiResponse.ok(repository.allMetroStations());
    }
}
