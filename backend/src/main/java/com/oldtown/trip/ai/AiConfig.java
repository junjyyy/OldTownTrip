package com.oldtown.trip.ai;

import com.oldtown.trip.ai.llm.DeepSeekAiService;
import com.oldtown.trip.ai.llm.QwenAiService;
import com.oldtown.trip.ai.rule.RuleBasedAiService;
import com.oldtown.trip.infra.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * AI provider 选择器：按 {@code ai.provider} 决定注入哪个实现。
 *
 * <p>这是需求书"两个 provider 可配置切换"的落地方式。
 * 三个实现都实现了 {@link AiService}，上层完全不感知具体是哪家。
 *
 * <p><b>降级在这里就完成，而不是等到调用时</b>：
 * 配了 {@code ai.provider=deepseek} 但没给 Key 时，直接返回规则引擎实例。
 * 这样 {@link AiService#providerName()} 会如实返回 {@code rule-based}，
 * 前端的"当前 AI 状态"和答辩现场"拔掉 Key 会怎样"的演示才是真的。
 * （如果这里仍返回 DeepSeekAiService，它会内部回落到规则引擎，
 * 行为虽然一致，但 providerName 会误导人。）
 */
@Configuration
public class AiConfig {

    private static final Logger log = LoggerFactory.getLogger(AiConfig.class);

    /** provider 配成 auto 时的行为：谁有 Key 用谁，都没 Key 用规则引擎 */
    private static final String AUTO = "auto";

    @Bean
    public AiService aiService(AiProperties props,
                               DeepSeekAiService deepSeek,
                               QwenAiService qwen,
                               AppProperties app) {
        // 离线模式：不碰任何大模型网络接口，直接规则引擎
        if (app.isOffline()) {
            log.info("app.offline=true，AI 直接使用规则引擎（不访问大模型）");
            return new RuleBasedAiService();
        }
        String provider = props.getProvider() == null
                ? AUTO : props.getProvider().trim().toLowerCase();

        AiService chosen = switch (provider) {
            // 显式指定：尊重用户的配置，没 Key 就降级
            case "qwen" -> hasText(props.getQwen().getApiKey()) ? qwen : degraded("qwen");
            case "deepseek" -> hasText(props.getDeepseek().getApiKey()) ? deepSeek : degraded("deepseek");
            case "rule" -> new RuleBasedAiService();
            // auto（默认）：哪个配了 Key 就用哪个，省得用户还要记住改 provider
            case AUTO -> pickByKey(props, deepSeek, qwen);
            default -> {
                log.warn("未知的 ai.provider={}，按 auto 处理", provider);
                yield pickByKey(props, deepSeek, qwen);
            }
        };

        log.info("AI provider: 配置={}，实际生效={}", provider, chosen.providerName());
        return chosen;
    }

    /**
     * 自动挑选：优先 DeepSeek，其次 Qwen，都没有则规则引擎。
     *
     * <p>这样用户只需在配置文件里填 Key，不用再同步修改 {@code ai.provider}——
     * 少一个会忘记改的地方，就少一类"明明填了 Key 却没生效"的问题。
     */
    private static AiService pickByKey(AiProperties props,
                                       DeepSeekAiService deepSeek,
                                       QwenAiService qwen) {
        if (hasText(props.getDeepseek().getApiKey())) {
            log.info("ai.provider=auto → 检测到 DeepSeek Key，使用 DeepSeek");
            return deepSeek;
        }
        if (hasText(props.getQwen().getApiKey())) {
            log.info("ai.provider=auto → 检测到通义千问 Key，使用通义千问");
            return qwen;
        }
        log.warn("ai.provider=auto 但两个大模型 Key 都没填，已降级为规则引擎；"
                + "偏好解析与冲突解释仍可用，只是不再是模型生成。");
        return new RuleBasedAiService();
    }

    /** 没 Key 时的降级：返回规则引擎，并打一条明确的日志方便排查。 */
    private static AiService degraded(String provider) {
        String hint = switch (provider) {
            case "deepseek" -> "DEEPSEEK_API_KEY";
            case "qwen" -> "DASHSCOPE_API_KEY";
            default -> "对应 provider 的 API Key";
        };
        log.warn("ai.provider={} 但未配置 API Key（环境变量 {}），已降级为规则引擎；"
                + "偏好解析与冲突解释仍可用，只是不再是模型生成。", provider, hint);
        return new RuleBasedAiService();
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
