package com.oldtown.trip.ai;

import java.util.List;

/**
 * AI 层的统一接口。
 *
 * <p>只有两个职责，对应需求书原文：
 * <ul>
 *   <li>{@link #parsePreference(String)} —— 把自然语言变成结构化约束（翻译）</li>
 *   <li>{@link #explainConflict(ConflictContext)} —— 把冲突解释成人话（解释）</li>
 * </ul>
 *
 * <p><b>刻意不做的事</b>：不让 AI 排路线。原因有三——
 * ① 大模型排不出可验证的时间窗；② 不可复现，答辩演示两次结果不一样；
 * ③ 挂了就没系统。排线永远是纯 Java，AI 只是"输入解析器"和"输出解释器"。
 */
public interface AiService {

    /**
     * 解析自然语言偏好。
     *
     * <p>实现必须保证：<b>永远不抛异常</b>。解析失败返回
     * {@link PreferenceConstraint#fallback(String)}，让上层无感降级。
     */
    PreferenceConstraint parsePreference(String naturalLanguage);

    /**
     * 解释一个规划冲突，给出人话建议。
     *
     * @return 直接可展示给用户的字符串；失败时返回固定话术
     */
    String explainConflict(ConflictContext context);

    /** 当前生效的 provider 名，用于前端展示与答辩演示"拔 Key 会怎样"。 */
    String providerName();

    /**
     * 冲突上下文（喂给 AI 的输入，不含任何用户隐私）。
     *
     * @param reason      硬约束违反的原始描述
     * @param dayIndex    第几天
     * @param involvedPoi 涉及的景点名
     * @param options     可选的处理方向
     */
    record ConflictContext(
            String reason,
            int dayIndex,
            List<String> involvedPoi,
            List<String> options
    ) {
        public ConflictContext {
            involvedPoi = involvedPoi == null ? List.of() : List.copyOf(involvedPoi);
            options = options == null ? List.of() : List.copyOf(options);
        }
    }
}
