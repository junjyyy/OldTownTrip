package com.oldtown.trip.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * AI 响应的演示缓存。
 *
 * <p>需求书要求"答辩证缓存 AI 响应"。动机很实际：
 * 答辩现场网络可能慢、模型可能排队，同一个偏好反复解析既慢又费钱。
 * 缓存之后，第一次解析完，后面演示就是瞬间返回。
 *
 * <p>设计上做成"可开关"（{@code ai.cache-enabled}），
 * 因为答辩时可能需要现场展示"真实的 AI 调用过程"，
 * 这时候关掉缓存才能看到耗时。
 */
@Component
public class AiCacheService {

    private static final Logger log = LoggerFactory.getLogger(AiCacheService.class);
    private static final Duration TTL = Duration.ofHours(24);
    private static final String PREFIX = "ai:pref:";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final AiProperties props;

    public AiCacheService(StringRedisTemplate redis, ObjectMapper objectMapper, AiProperties props) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.props = props;
    }

    /**
     * 带缓存的偏好解析。
     *
     * <p>缓存不可用时（Redis 挂了）直接走 loader，绝不影响主流程。
     */
    public PreferenceConstraint parseWithCache(AiService ai, String text) {
        if (!props.isCacheEnabled() || text == null || text.isBlank()) {
            return ai.parsePreference(text);
        }

        String key = PREFIX + hash(text);
        try {
            String cached = redis.opsForValue().get(key);
            if (cached != null && !cached.isBlank()) {
                PreferenceConstraint hit = objectMapper.readValue(cached, PreferenceConstraint.class);
                log.debug("AI 偏好缓存命中：{}", text);
                return hit;
            }
        } catch (Exception e) {
            log.debug("读取 AI 缓存失败（忽略）：{}", e.getMessage());
        }

        PreferenceConstraint result = resolve(ai, text);

        try {
            redis.opsForValue().set(key, objectMapper.writeValueAsString(result), TTL.toSeconds(),
                    java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            log.debug("写入 AI 缓存失败（忽略）：{}", e.getMessage());
        }
        return result;
    }

    private PreferenceConstraint resolve(AiService ai, String text) {
        Supplier<PreferenceConstraint> s = () -> ai.parsePreference(text);
        return s.get();
    }

    /** 清空 AI 缓存（管理接口用，答辩前重置演示环境）。 */
    public long clear() {
        try {
            var keys = redis.keys(PREFIX + "*");
            if (keys == null || keys.isEmpty()) {
                return 0;
            }
            Long removed = redis.delete(keys);
            return removed == null ? 0 : removed;
        } catch (Exception e) {
            log.warn("清空 AI 缓存失败：{}", e.getMessage());
            return 0;
        }
    }

    private String hash(String text) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
            return java.util.HexFormat.of().formatHex(
                    md.digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return Integer.toHexString(text.hashCode());
        }
    }
}
