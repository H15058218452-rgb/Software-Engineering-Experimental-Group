package com.example.shop.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 大模型接入配置（阶段4 · 22782）。
 *
 * 默认指向本地 Ollama（OpenAI 兼容协议，零成本、断网可用）；
 * 需要切换到 DeepSeek 时只改 application-local.yml 或环境变量，不改代码。
 */
@Component
@ConfigurationProperties(prefix = "llm")
public class LlmProperties {

    /** OpenAI 兼容的 base url，例如 http://localhost:11434/v1 或 https://api.deepseek.com/v1 */
    private String baseUrl = "http://localhost:11434/v1";
    /** 模型名，Ollama 用 qwen2.5:1.5b（约 1GB，演示够用），DeepSeek 用 deepseek-chat */
    private String model = "qwen2.5:1.5b";
    /** 本地 Ollama 不校验 key，占位即可；DeepSeek 从环境变量 LLM_API_KEY 注入 */
    private String apiKey = "ollama";
    /** 单次调用超时（秒），本地 7B 首次加载较慢，默认放宽到 90 秒 */
    private int timeoutSeconds = 90;

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }
    public int getTimeoutSeconds() { return timeoutSeconds; }
    public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
}
