package com.oldtown.trip.api;

import com.oldtown.trip.common.ApiResponse;
import com.oldtown.trip.experiment.ExperimentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 对比实验接口：跑 6 个用例 × 3 种算法，返回指标表。
 *
 * <p>答辩时前端"实验"页直接调这个接口，把表格和图表画出来。
 */
@Tag(name = "对比实验", description = "6 用例 × 3 算法 × 7 指标")
@RestController
@RequestMapping("/api/experiment")
public class ExperimentController {

    private final ExperimentService experimentService;

    public ExperimentController(ExperimentService experimentService) {
        this.experimentService = experimentService;
    }

    @Operation(summary = "跑全部对比实验", description = "会写入 plan_result 表，耗时取决于用例数")
    @PostMapping("/run")
    public ApiResponse<List<ExperimentService.ExperimentRow>> runAll() {
        return ApiResponse.ok(experimentService.runAll());
    }

    @Operation(summary = "查看实验说明")
    @GetMapping("/info")
    public ApiResponse<Info> info() {
        return ApiResponse.ok(new Info(
                List.of("manual（人工规则：按评分排序，不优化）",
                        "two_opt（本项目：最近邻 + 2-opt + 时间窗校验）",
                        "ortools（对照基线：OR-Tools Routing 库求最优顺序）"),
                List.of("求解耗时 elapsedMs",
                        "可行性 feasible",
                        "总交通时间 travelMinutes",
                        "景点数 stops",
                        "门票总计 ticketTotal",
                        "预算偏差 budgetDeviation",
                        "偏好满足度 preferenceScore")));
    }

    /** 实验说明。 */
    public record Info(List<String> algorithms, List<String> metrics) {
    }
}
