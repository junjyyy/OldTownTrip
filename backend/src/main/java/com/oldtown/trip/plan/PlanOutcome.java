package com.oldtown.trip.plan;

import com.oldtown.trip.ai.PreferenceConstraint;
import com.oldtown.trip.planner.core.ItineraryAssembler;
import com.oldtown.trip.planner.model.Itinerary;
import com.oldtown.trip.planner.model.PlanMetrics;

/**
 * 规划结果包：行程 + 指标 + 偏好 + 天气 + provider。
 *
 * @param itinerary  行程本体
 * @param metrics    评估指标
 * @param preference 实际使用的偏好约束（前端展示"我理解到的是…"）
 * @param weather    天气（可能为 null）
 * @param aiProvider 实际生效的 AI provider
 * @param conflictExplanation 冲突解释（行程不可行时给出；可行时为 null）
 */
public record PlanOutcome(
        Itinerary itinerary,
        PlanMetrics metrics,
        PreferenceConstraint preference,
        ItineraryAssembler.WeatherBrief weather,
        String aiProvider,
        String conflictExplanation
) {
}
