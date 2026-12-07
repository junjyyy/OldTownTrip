package com.oldtown.trip.ai.llm;

import com.oldtown.trip.ai.AiService;
import com.oldtown.trip.ai.PreferenceConstraint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 大模型 provider 的公共基类：负责<b>超时、重试、脏 JSON 处理</b>，
 * 子类只需要实现"怎么调那家 API"和"怎么取回文本"。
 *
 * <h3>需求书要求的四件事，全在这里</h3>
 * <ol>
 *   <li><b>超时</b>：连接 5s / 读取 10s（Spring 的 RestClient 通过 requestFactory 设）；</li>
 *   <li><b>重试 1 次 + 指数退避</b>：仅对 429 / 5xx 重试，
 *       <b>400 这类 schema 错误不重试</b>（重试也不会好，白白浪费钱）；</li>
 *   <li><b>脏 JSON</b>：大模型经常用 ```json 包一层，
 *       先剥离代码块再解析；解析失败就降级，<b>绝不把脏数据喂给 TSP</b>；</li>
 *   <li><b>降级</b>：任何失败都返回规则引擎的结果，主流程无感。</li>
 * </ol>
 */
public abstract class AbstractLlmAiService implements AiService {

    private static final Logger log = LoggerFactory.getLogger(AbstractLlmAiService.class);

    /** 退避基数：第 1 次重试等 500ms */
    private static final long BACKOFF_BASE_MS = 500;

    /** 大模型降级次数（无凭据 / 调用失败 / 脏 JSON 兜底），数据质量监控用。 */
    protected static final AtomicLong DEGRADED_COUNT = new AtomicLong();

    /** 全局降级计数（供 AdminController 健康检查读取）。 */
    public static long degradedCount() {
        return DEGRADED_COUNT.get();
    }

    protected final RestClient restClient;

    protected AbstractLlmAiService() {
        org.springframework.http.client.SimpleClientHttpRequestFactory factory =
                new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /** 子类：把提示词发出去，拿回纯文本。 */
    protected abstract String chat(String systemPrompt, String userPrompt) throws Exception;

    /** 子类：是否有可用凭据。没有就直接降级，不发请求。 */
    protected abstract boolean hasCredentials();

    @Override
    public PreferenceConstraint parsePreference(String naturalLanguage) {
        if (!hasCredentials()) {
            DEGRADED_COUNT.incrementAndGet();
            return fallback().parsePreference(naturalLanguage);
        }
        if (naturalLanguage == null || naturalLanguage.isBlank()) {
            return fallback().parsePreference(naturalLanguage);
        }

        String system = """
                你是行程规划系统的偏好解析器。把用户的话解析成 JSON，只输出 JSON，不要任何解释。
                JSON 格式：
                {
                  "tags": ["历史文化"],       // 取值只能来自：历史文化、博物馆、自然景观、建筑、夜景、美食、小吃、购物、本地、室内、室外
                  "companion": "朋友",        // 取值：独自、情侣、亲子、长辈、朋友
                  "preferIndoor": false,
                  "lowWalking": false,
                  "budgetPerPerson": null,    // 数字或 null
                  "days": null,               // 1~3 或 null
                  "notes": "一句话说明你的理解"
                }
                """;

        try {
            String raw = callWithRetry(system, naturalLanguage);
            PreferenceConstraint parsed = parseJson(raw);
            if (parsed != null) {
                return parsed;
            }
            log.warn("{} 返回的 JSON 无法解析，降级规则引擎。原始响应前 200 字：{}",
                    providerName(), abbreviate(raw));
        } catch (Exception e) {
            log.warn("{} 调用失败，降级规则引擎：{}", providerName(), e.getMessage());
        }
        DEGRADED_COUNT.incrementAndGet();
        return fallback().parsePreference(naturalLanguage);
    }

    @Override
    public String explainConflict(ConflictContext context) {
        if (!hasCredentials()) {
            DEGRADED_COUNT.incrementAndGet();
            return fallback().explainConflict(context);
        }
        String system = """
                你是行程规划系统的解释器。用户排行程遇到冲突，请用 2~3 句中文给出可执行建议。
                要求：不道歉、不啰嗦、直接给方案，不要输出 JSON。
                """;
        String user = "冲突：" + context.reason()
                + "\n第几天：" + context.dayIndex()
                + "\n涉及景点：" + String.join("、", context.involvedPoi())
                + "\n可选方向：" + String.join("、", context.options());

        try {
            String text = callWithRetry(system, user);
            if (text != null && !text.isBlank()) {
                return text.trim();
            }
        } catch (Exception e) {
            log.warn("{} 解释冲突失败，降级规则引擎：{}", providerName(), e.getMessage());
        }
        DEGRADED_COUNT.incrementAndGet();
        return fallback().explainConflict(context);
    }

    /**
     * 带重试的调用：最多 2 次（1 次原始 + 1 次重试），指数退避。
     *
     * <p>只对可重试错误重试：429（限流）、5xx（服务端故障）、网络超时。
     * 400 / 401 / 403 这类客户端错误重试没有意义。
     */
    private String callWithRetry(String system, String user) throws Exception {
        Exception last = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                return chat(system, user);
            } catch (Exception e) {
                last = e;
                if (!isRetryable(e) || attempt == 2) {
                    throw e;
                }
                long sleep = BACKOFF_BASE_MS * (1L << (attempt - 1));
                log.debug("{} 第 {} 次调用失败，{}ms 后重试：{}", providerName(), attempt, sleep, e.getMessage());
                Thread.sleep(sleep);
            }
        }
        throw last == null ? new IllegalStateException("未知错误") : last;
    }

    /** 判断异常是否值得重试。 */
    protected boolean isRetryable(Exception e) {
        String msg = String.valueOf(e.getMessage());
        // 网络类
        if (e instanceof java.net.SocketTimeoutException
                || e instanceof java.net.ConnectException
                || e instanceof org.springframework.web.client.ResourceAccessException) {
            return true;
        }
        // HTTP 状态码：429 / 5xx 可重试
        if (e instanceof org.springframework.web.client.HttpStatusCodeException http) {
            int code = http.getStatusCode().value();
            return code == 429 || code >= 500;
        }
        // 消息里带状态码的兜底判断
        return msg.contains("429") || msg.contains("500") || msg.contains("502")
                || msg.contains("503") || msg.contains("504");
    }

    /**
     * 解析大模型返回的 JSON，容忍 ```json 代码块包裹。
     *
     * @return 解析失败返回 null（调用方据此降级）
     */
    protected PreferenceConstraint parseJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String json = stripCodeFence(raw);
        try {
            com.fasterxml.jackson.databind.JsonNode n =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);

            List<String> tags = new java.util.ArrayList<>();
            if (n.path("tags").isArray()) {
                n.path("tags").forEach(t -> {
                    String s = t.asText("").trim();
                    if (!s.isEmpty()) {
                        tags.add(s);
                    }
                });
            }
            String companion = n.path("companion").asText("朋友");
            if (!List.of("独自", "情侣", "亲子", "长辈", "朋友").contains(companion)) {
                companion = "朋友";
            }
            Double budget = n.path("budgetPerPerson").isNumber()
                    ? n.path("budgetPerPerson").asDouble() : null;
            Integer days = n.path("days").isNumber() ? n.path("days").asInt() : null;
            if (days != null && (days < 1 || days > 3)) {
                days = null;
            }

            return new PreferenceConstraint(tags, companion,
                    n.path("preferIndoor").asBoolean(false),
                    n.path("lowWalking").asBoolean(false),
                    budget, days,
                    n.path("notes").asText(""));
        } catch (Exception e) {
            log.debug("JSON 解析失败：{}", e.getMessage());
            return null;
        }
    }

    /** 剥离 ```json ... ``` 包裹。 */
    static String stripCodeFence(String raw) {
        String s = raw.trim();
        if (!s.startsWith("```")) {
            // 有些模型会先说话再给 JSON，抓第一个 { 到最后一个 }
            int start = s.indexOf('{');
            int end = s.lastIndexOf('}');
            if (start >= 0 && end > start) {
                return s.substring(start, end + 1);
            }
            return s;
        }
        int firstNewline = s.indexOf('\n');
        if (firstNewline < 0) {
            return s.replace("```", "").trim();
        }
        String body = s.substring(firstNewline + 1);
        int close = body.lastIndexOf("```");
        if (close >= 0) {
            body = body.substring(0, close);
        }
        return body.trim();
    }

    private String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 200 ? s : s.substring(0, 200) + "...";
    }

    /** 降级用的规则引擎，每个子类共享一份即可。 */
    protected AiService fallback() {
        return FallbackHolder.INSTANCE;
    }

    private static final class FallbackHolder {
        private static final AiService INSTANCE =
                new com.oldtown.trip.ai.rule.RuleBasedAiService();
    }

    /** 供子类构造请求体时复用。 */
    protected static Map<String, Object> message(String role, String content) {
        return Map.of("role", role, "content", content);
    }
}
