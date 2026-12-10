package com.example.shop.client;

import com.example.shop.common.BizException;
import com.example.shop.common.ErrorCode;
import com.example.shop.config.LlmProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 大模型客户端（阶段4 · 22782）：按 OpenAI Chat Completions 协议调用。
 * Ollama 与 DeepSeek 都兼容该协议，因此切换只依赖配置，无需改代码。
 */
@Component
public class LlmClient {

    private final LlmProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public LlmClient(LlmProperties properties) {
        this.properties = properties;
    }

    /** 传入 [{role, content}]，返回助手回复文本；调用失败抛 SYSTEM_ERROR，由上层决定是否降级 */
    public String chat(List<Map<String, String>> messages) {
        try {
            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", properties.getModel());
            body.put("temperature", 0.3);
            body.put("stream", false);
            ArrayNode arr = body.putArray("messages");
            for (Map<String, String> m : messages) {
                arr.addObject().put("role", m.get("role")).put("content", m.get("content"));
            }

            HttpRequest request = HttpRequest.newBuilder(URI.create(normalize(properties.getBaseUrl()) + "/chat/completions"))
                    .timeout(Duration.ofSeconds(properties.getTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                throw new BizException(ErrorCode.SYSTEM_ERROR.getCode(),
                        "大模型服务返回 " + response.statusCode());
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (content.isMissingNode() || content.asText().isBlank()) {
                throw new BizException(ErrorCode.SYSTEM_ERROR.getCode(), "大模型返回内容为空");
            }
            return content.asText();
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ErrorCode.SYSTEM_ERROR.getCode(), "大模型调用失败：" + e.getMessage());
        }
    }

    /** 当前生效的模型标识，便于前端/测试面板展示 */
    public String modelName() {
        return properties.getModel();
    }

    private String normalize(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return "http://localhost:11434/v1";
        }
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }
}
