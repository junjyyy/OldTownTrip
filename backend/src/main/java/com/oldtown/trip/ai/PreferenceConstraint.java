package com.oldtown.trip.ai;

import java.util.List;

/**
 * 从自然语言偏好中解析出的结构化约束。
 *
 * <p>这是"AI 只做翻译，不做优化"的落点：AI 负责把
 * "我想带我爸妈随便逛逛，别走太多路，最好有老广州味道"
 * 变成下面这个对象；真正排线交给纯 Java 的 2-opt。
 *
 * @param tags            识别出的偏好标签
 * @param companion       同行类型
 * @param preferIndoor    是否偏好室内（"怕下雨""太晒"）
 * @param lowWalking      是否要求少走路（"腿脚不好""带娃"）
 * @param budgetPerPerson 人均预算，null 表示没提
 * @param days            提到几天，null 表示没提
 * @param notes           给用户看的一句人话解释
 */
public record PreferenceConstraint(
        List<String> tags,
        String companion,
        boolean preferIndoor,
        boolean lowWalking,
        Double budgetPerPerson,
        Integer days,
        String notes
) {

    public PreferenceConstraint {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }

    /** 规则引擎兜底时用的最小实现。 */
    public static PreferenceConstraint fallback(String raw) {
        return new PreferenceConstraint(List.of(), "朋友", false, false, null, null,
                "未能识别偏好，已使用默认策略：" + (raw == null ? "" : raw));
    }
}
