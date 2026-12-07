package com.oldtown.trip.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI 层配置，对应 {@code ai.*}。
 *
 * <p>关键开关：{@code ai.provider = auto | deepseek | qwen | rule}。
 * {@code auto}（默认）会按"谁有 Key 用谁"自动挑选，用户不必手动同步这个字段；
 * 答辩时可以现场改成 {@code rule}，演示"AI 完全不可用系统照样出结果"。
 */
@Component
@ConfigurationProperties(prefix = "ai")
public class AiProperties {

    /**
     * auto | deepseek | qwen | rule
     *
     * <p>默认 {@code auto}：哪个 provider 配了 Key 就用哪个，都没配则用规则引擎。
     * 想强制指定或演示降级时，再改成具体值。
     */
    private String provider = "auto";

    /** 演示模式：命中缓存直接返回，不再调 AI（答辩省时省钱） */
    private boolean cacheEnabled = true;

    private final DeepSeek deepseek = new DeepSeek();
    private final Qwen qwen = new Qwen();

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public boolean isCacheEnabled() {
        return cacheEnabled;
    }

    public void setCacheEnabled(boolean cacheEnabled) {
        this.cacheEnabled = cacheEnabled;
    }

    public DeepSeek getDeepseek() {
        return deepseek;
    }

    public Qwen getQwen() {
        return qwen;
    }

    /** DeepSeek 配置。 */
    public static class DeepSeek {
        private String apiKey = "";
        private String baseUrl = "https://api.deepseek.com/v1";
        private String model = "deepseek-chat";

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }
    }

    /** 通义千问配置。 */
    public static class Qwen {
        private String apiKey = "";
        private String baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1";
        private String model = "qwen-plus";

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }
    }
}
