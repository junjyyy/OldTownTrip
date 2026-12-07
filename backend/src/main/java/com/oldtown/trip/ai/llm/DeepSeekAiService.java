package com.oldtown.trip.ai.llm;

import com.oldtown.trip.ai.AiProperties;
import io.github.pigmesh.ai.deepseek.core.DeepSeekClient;
import io.github.pigmesh.ai.deepseek.core.chat.ChatCompletionRequest;
import io.github.pigmesh.ai.deepseek.core.chat.ChatCompletionResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * DeepSeek provider（主 provider）。
 *
 * <p>使用需求书点名的 {@code io.github.pig-mesh.ai:deepseek-spring-boot-starter}（deepseek4j 1.6.1），
 * 由它的自动配置产出 {@link DeepSeekClient}，这里只做「拼 prompt → 发请求 → 取 content」三件事。
 *
 * <p><b>为什么用 {@link ObjectProvider} 而不是直接注入：</b>
 * 该 starter 的 {@code DeepSeekAutoConfiguration#deepSeekClient} 上标了
 * {@code @ConditionalOnProperty(prefix = "deepseek", name = "api-key")}——
 * 也就是说 <b>没有配置 api-key 时，容器里根本不存在 DeepSeekClient bean</b>。
 * 若构造器硬依赖它，未配 Key 的机器会直接启动失败，这违背需求书
 * "外部服务不可用也要能出结果"的降级要求。改成可选注入后：
 * 没 Key → 拿不到 client → {@link #hasCredentials()} 返回 false →
 * 父类自动降级到规则引擎，应用照常启动。
 *
 * <p>超时、重试、脏 JSON 剥离、降级全部在父类 {@link AbstractLlmAiService} 里，
 * 换 provider（例如换成 {@link QwenAiService}）时这些逻辑一行都不用改 ——
 * 这正是 {@code AiService} 接口存在的意义。
 */
@Component
public class DeepSeekAiService extends AbstractLlmAiService {

    private final AiProperties props;
    private final ObjectProvider<DeepSeekClient> clientProvider;

    public DeepSeekAiService(AiProperties props, ObjectProvider<DeepSeekClient> clientProvider) {
        this.props = props;
        this.clientProvider = clientProvider;
    }

    @Override
    public String providerName() {
        return "deepseek";
    }

    /**
     * 两个条件同时满足才算"能用"：
     * 配置里有 Key，且 starter 的自动配置确实产出了 client。
     */
    @Override
    protected boolean hasCredentials() {
        String key = props.getDeepseek().getApiKey();
        return key != null && !key.isBlank() && clientProvider.getIfAvailable() != null;
    }

    @Override
    protected String chat(String systemPrompt, String userPrompt) {
        DeepSeekClient client = clientProvider.getIfAvailable();
        if (client == null) {
            // 理论上走不到这里（父类先查 hasCredentials），保险起见抛出让父类降级
            throw new IllegalStateException("DeepSeekClient 未初始化：请配置 deepseek.api-key 或环境变量 DEEPSEEK_API_KEY");
        }

        ChatCompletionRequest request = ChatCompletionRequest.builder()
                .model(props.getDeepseek().getModel())
                .addSystemMessage(systemPrompt)
                .addUserMessage(userPrompt)
                .temperature(0.2)
                .stream(false)
                .build();

        ChatCompletionResponse response = client.chatCompletion(request).execute();
        return response == null ? null : response.content();
    }
}
