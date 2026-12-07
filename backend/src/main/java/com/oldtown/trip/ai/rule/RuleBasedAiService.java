package com.oldtown.trip.ai.rule;

import com.oldtown.trip.ai.AiService;
import com.oldtown.trip.ai.PreferenceConstraint;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 规则引擎兜底实现 —— <b>AI 挂了怎么办</b>的标准答案。
 *
 * <p>用关键词匹配把自然语言映射成结构化约束。能力远不如大模型，
 * 但有一个致命优点：<b>永远可用、永远可复现、零成本</b>。
 * 答辩时拔掉 API Key，系统仍然出结果，靠的就是这个类。
 *
 * <p>规则设计原则：宁可少识别，不要识别错。比如"历史"命中"历史文化"，
 * 但"不想要历史景点"这种否定句本项目不处理（会识别成正向），
 * 这属于已知限制，如实写在文档里比硬凑更可信。
 */
public class RuleBasedAiService implements AiService {

    /** 关键词 → 标签。顺序有意义：先匹配更具体的。 */
    private static final Map<String, List<String>> TAG_RULES = Map.ofEntries(
            Map.entry("历史", List.of("历史文化")),
            Map.entry("古迹", List.of("历史文化")),
            Map.entry("文化", List.of("历史文化")),
            Map.entry("博物馆", List.of("博物馆", "室内")),
            Map.entry("展览", List.of("博物馆", "室内")),
            Map.entry("建筑", List.of("建筑")),
            Map.entry("老广州", List.of("历史文化", "本地")),
            Map.entry("西关", List.of("历史文化", "本地")),
            Map.entry("夜景", List.of("夜景")),
            Map.entry("珠江", List.of("夜景", "游船")),
            Map.entry("自然", List.of("自然景观")),
            Map.entry("公园", List.of("自然景观", "公园")),
            Map.entry("美食", List.of("美食", "小吃")),
            Map.entry("小吃", List.of("小吃")),
            Map.entry("吃", List.of("美食")),
            Map.entry("购物", List.of("购物")),
            Map.entry("拍照", List.of("建筑"))
    );

    /** 室内倾向关键词 */
    private static final List<String> INDOOR_WORDS = List.of(
            "下雨", "怕晒", "太晒", "室内", "空调", "凉快", "阴天");

    /** 少走路关键词 */
    private static final List<String> LOW_WALK_WORDS = List.of(
            "少走路", "走不动", "腿脚", "老人", "长辈", "爸妈", "小孩", "娃", "婴儿", "轮椅");

    @Override
    public PreferenceConstraint parsePreference(String naturalLanguage) {
        if (naturalLanguage == null || naturalLanguage.isBlank()) {
            return PreferenceConstraint.fallback("");
        }
        String text = naturalLanguage.toLowerCase();

        List<String> tags = new ArrayList<>();
        TAG_RULES.forEach((keyword, mapped) -> {
            if (text.contains(keyword)) {
                for (String t : mapped) {
                    if (!tags.contains(t)) {
                        tags.add(t);
                    }
                }
            }
        });

        boolean preferIndoor = INDOOR_WORDS.stream().anyMatch(text::contains);
        boolean lowWalking = LOW_WALK_WORDS.stream().anyMatch(text::contains);
        if (preferIndoor && !tags.contains("室内")) {
            tags.add("室内");
        }

        String companion = detectCompanion(text);
        Integer days = detectDays(text);
        Double budget = detectBudget(text);

        String notes = "规则引擎解析（未调用大模型）：识别到 "
                + (tags.isEmpty() ? "无明确偏好标签" : "偏好 " + String.join("、", tags))
                + (lowWalking ? "，需要少走路" : "")
                + (preferIndoor ? "，倾向室内" : "")
                + (companion != null ? "，同行类型 " + companion : "")
                + (days != null ? "，" + days + " 天" : "")
                + (budget != null ? "，人均预算约 " + budget.intValue() + " 元" : "")
                + "。";

        return new PreferenceConstraint(tags, companion == null ? "朋友" : companion,
                preferIndoor, lowWalking, budget, days, notes);
    }

    private String detectCompanion(String text) {
        if (text.contains("爸妈") || text.contains("父母") || text.contains("长辈")
                || text.contains("老人") || text.contains("父母")) {
            return "长辈";
        }
        if (text.contains("孩子") || text.contains("小孩") || text.contains("娃")
                || text.contains("亲子") || text.contains("宝宝")) {
            return "亲子";
        }
        if (text.contains("情侣") || text.contains("女朋友") || text.contains("男朋友")
                || text.contains("对象") || text.contains("老婆") || text.contains("老公")) {
            return "情侣";
        }
        if (text.contains("自己") || text.contains("独自") || text.contains("一个人")) {
            return "独自";
        }
        if (text.contains("朋友") || text.contains("同学") || text.contains("同事")) {
            return "朋友";
        }
        return null;
    }

    private Integer detectDays(String text) {
        // 中文数字优先
        if (text.contains("两天") || text.contains("二天")) {
            return 2;
        }
        if (text.contains("三天")) {
            return 3;
        }
        if (text.contains("一天") || text.contains("当日") || text.contains("当天来回")) {
            return 1;
        }
        // 阿拉伯数字："2天""2 天"
        for (int i = 1; i <= 3; i++) {
            if (text.contains(i + "天") || text.contains(i + " 天")) {
                return i;
            }
        }
        return null;
    }

    private Double detectBudget(String text) {
        // 抓"预算500""人均200"这类
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(预算|人均|大概|大约)?\\s*(\\d{2,5})\\s*(元|块|rmb)?")
                .matcher(text);
        Double best = null;
        while (m.find()) {
            String num = m.group(2);
            if (num == null) {
                continue;
            }
            try {
                double v = Double.parseDouble(num);
                if (v >= 30 && v <= 100000) {
                    best = v;
                }
            } catch (NumberFormatException ignored) {
                // 忽略
            }
        }
        return best;
    }

    @Override
    public String explainConflict(ConflictContext context) {
        StringBuilder sb = new StringBuilder();
        sb.append("第 ").append(context.dayIndex()).append(" 天有个冲突：")
                .append(context.reason()).append("。");

        if (!context.involvedPoi().isEmpty()) {
            sb.append("涉及：").append(String.join("、", context.involvedPoi())).append("。");
        }

        String reason = context.reason() == null ? "" : context.reason();
        if (reason.contains("关门") || reason.contains("逛不完")) {
            sb.append("建议：把其中一个景点换成同区域、关门更晚的，或者缩短前一站的停留时间。");
        } else if (reason.contains("末班车")) {
            sb.append("建议：这一段改打车，或者把路线调整成先远后近，避免最后还要长距离回程。");
        } else if (reason.contains("每日时长上限")) {
            sb.append("建议：减掉一个景点，或者把部分景点挪到第二天。");
        } else if (reason.contains("超过每日结束时刻")) {
            sb.append("建议：提前出发，或者当天只保留核心景点。");
        } else {
            sb.append("建议：适当放宽时间，或减少这一天的景点数量。");
        }
        return sb.toString();
    }

    @Override
    public String providerName() {
        return "rule-based";
    }
}
