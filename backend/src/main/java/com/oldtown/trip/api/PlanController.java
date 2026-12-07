package com.oldtown.trip.api;

import com.oldtown.trip.ai.AiService;
import com.oldtown.trip.ai.PreferenceConstraint;
import com.oldtown.trip.api.dto.PlanRequest;
import com.oldtown.trip.api.dto.PlanResponse;
import com.oldtown.trip.common.ApiResponse;
import com.oldtown.trip.plan.PlanOutcome;
import com.oldtown.trip.plan.PlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 行程规划主接口。
 */
@Tag(name = "行程规划", description = "多约束分层行程生成")
@RestController
@RequestMapping("/api/plan")
public class PlanController {

    private final PlanService planService;

    public PlanController(PlanService planService) {
        this.planService = planService;
    }

    /**
     * 生成行程。
     *
     * <p>最简用法：只传自然语言。
     * <pre>{"naturalLanguage": "想带爸妈两天，少走路，看看老广州"}</pre>
     */
    @Operation(summary = "生成行程", description = "可只用自然语言，也可用结构化表单字段")
    @PostMapping
    public ApiResponse<PlanResponse> plan(@RequestBody PlanRequest request) {
        PlanOutcome outcome = planService.plan(request.toCommand());
        return ApiResponse.ok(PlanResponse.from(
                outcome.itinerary(), outcome.metrics(), outcome.weather(),
                outcome.aiProvider(), outcome.conflictExplanation()));
    }

    /**
     * 只解析偏好，不排线 —— 前端"我理解到的偏好"预览用。
     */
    @Operation(summary = "解析偏好", description = "把自然语言变成结构化约束，不生成行程")
    @GetMapping("/parse")
    public ApiResponse<PreferenceConstraint> parse(@RequestParam String text) {
        return ApiResponse.ok(planService.parseOnly(text));
    }

    /**
     * 解释一个冲突（供前端"为什么排不进去"气泡使用）。
     */
    @Operation(summary = "解释冲突")
    @GetMapping("/explain")
    public ApiResponse<String> explain(@RequestParam String reason,
                                       @RequestParam(defaultValue = "1") int dayIndex) {
        AiService ai = planService.aiService();
        return ApiResponse.ok(ai.explainConflict(
                new AiService.ConflictContext(reason, dayIndex,
                        java.util.List.of(), java.util.List.of("减少景点", "延长时间", "改用打车"))));
    }
}
