package com.oldtown.trip.ai.llm;

import com.alibaba.dashscope.aigc.generation.Generation;
import com.alibaba.dashscope.aigc.generation.GenerationOutput;
import com.alibaba.dashscope.aigc.generation.GenerationParam;
import com.alibaba.dashscope.aigc.generation.GenerationResult;
import com.alibaba.dashscope.common.Message;
import com.alibaba.dashscope.common.Role;
import com.alibaba.dashscope.protocol.Protocol;
import com.oldtown.trip.ai.AiProperties;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 通义千问（DashScope）provider（备 provider）。
 *
 * <h3>两条通路，按 base-url 自动选择</h3>
 * <ol>
 *   <li><b>OpenAI 兼容模式</b>（base-url 含 {@code /compatible-mode}）：
 *       POST {@code {baseUrl}/chat/completions}，和 DeepSeek 一样的协议。
 *       阿里云现在主推这个入口，模型名可以是千问，也可以是它托管的第三方模型。</li>
 *   <li><b>DashScope 原生</b>（其它 base-url）：用需求书点名的
 *       {@code com.alibaba:dashscope-sdk-java} 的 {@link Generation}。</li>
 * </ol>
 *
 * <p><b>踩过的坑（别再踩）</b>：{@code Generation(String, String)} 的第一个参数是
 * <b>protocol</b>（{@code "http"} / {@code "websocket"}），第二个才是 baseUrl。
 * 早先按直觉写成 {@code new Generation(null, apiKey)}，SDK 内部执行
 * {@code protocol.equals(...)} 时直接抛 {@code NullPointerException}，
 * 表现为"调用失败、降级规则引擎"，看起来像 Key 有问题，其实是参数位置错了。
 * 正确写法是 {@code new Generation(Protocol.HTTP.getValue())}，
 * apiKey 交给 {@code GenerationParam.builder().apiKey(...)} 传。
 */
@Component
public class QwenAiService extends AbstractLlmAiService {

    private final AiProperties props;

    public QwenAiService(AiProperties props) {
        this.props = props;
    }

    @Override
    public String providerName() {
        return "qwen";
    }

    @Override
    protected boolean hasCredentials() {
        String key = props.getQwen().getApiKey();
        if (key != null && !key.isBlank()) {
            return true;
        }
        // 回落到环境变量
        String env = System.getenv("DASHSCOPE_API_KEY");
        return env != null && !env.isBlank();
    }

    @Override
    protected String chat(String systemPrompt, String userPrompt) throws Exception {
        String apiKey = resolveKey();
        String baseUrl = props.getQwen().getBaseUrl();
        String model = props.getQwen().getModel();

        if (baseUrl != null && baseUrl.contains("compatible-mode")) {
            return chatCompatible(baseUrl, apiKey, model, systemPrompt, userPrompt);
        }
        return chatNative(apiKey, baseUrl, model, systemPrompt, userPrompt);
    }

    // ==================== 通路一：OpenAI 兼容模式 ====================

    private String chatCompatible(String baseUrl, String apiKey, String model,
                                  String systemPrompt, String userPrompt) {
        String url = baseUrl.endsWith("/") ? baseUrl + "chat/completions"
                : baseUrl + "/chat/completions";

        Map<String, Object> body = Map.of(
                "model", model,
                "messages", List.of(
                        chatMessage("system", systemPrompt),
                        chatMessage("user", userPrompt)),
                "temperature", 0.2,
                "stream", false);

        Map<?, ?> resp = restClient.post()
                .uri(url)
                .header("Authorization", "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Map.class);

        return extractCompatible(resp);
    }

    private static Map<String, String> chatMessage(String role, String content) {
        return Map.of("role", role, "content", content);
    }

    /** 从 {@code choices[0].message.content} 取文本。 */
    private String extractCompatible(Map<?, ?> resp) {
        if (resp == null) {
            return null;
        }
        Object choices = resp.get("choices");
        if (!(choices instanceof List<?> list) || list.isEmpty()) {
            return null;
        }
        Object first = list.get(0);
        if (!(first instanceof Map<?, ?> choice)) {
            return null;
        }
        Object message = choice.get("message");
        if (!(message instanceof Map<?, ?> msg)) {
            return null;
        }
        Object content = msg.get("content");
        return content == null ? null : content.toString();
    }

    // ==================== 通路二：DashScope 原生 SDK ====================

    private String chatNative(String apiKey, String baseUrl, String model,
                              String systemPrompt, String userPrompt) throws Exception {
        String protocol = Protocol.HTTP.getValue();

        // 第一个参数是 protocol，不是 baseUrl —— 传错会 NPE
        Generation generation = (baseUrl == null || baseUrl.isBlank())
                ? new Generation(protocol)
                : new Generation(protocol, baseUrl);

        GenerationParam param = GenerationParam.builder()
                .apiKey(apiKey)
                .model(model)
                .messages(List.of(
                        Message.builder().role(Role.SYSTEM.getValue()).content(systemPrompt).build(),
                        Message.builder().role(Role.USER.getValue()).content(userPrompt).build()))
                .temperature(0.2f)
                .resultFormat(GenerationParam.ResultFormat.MESSAGE)
                .build();

        GenerationResult result = generation.call(param);
        return extractNative(result);
    }

    private String extractNative(GenerationResult result) {
        if (result == null || result.getOutput() == null) {
            return null;
        }
        GenerationOutput output = result.getOutput();
        if (output.getChoices() != null && !output.getChoices().isEmpty()) {
            Message msg = output.getChoices().get(0).getMessage();
            if (msg != null && msg.getContent() != null) {
                return msg.getContent();
            }
        }
        return output.getText();
    }

    private String resolveKey() {
        String configured = props.getQwen().getApiKey();
        return (configured == null || configured.isBlank())
                ? System.getenv("DASHSCOPE_API_KEY") : configured;
    }
}
