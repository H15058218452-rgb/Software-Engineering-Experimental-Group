package com.example.shop.dto;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.util.List;

/**
 * 商家智能体 Chat DTO（阶段4 · 22783）。
 */
public interface AgentChatDtos {

    /**
     * sessionId 不传时由服务端生成，多轮对话沿用同一个即可。
     * 兼容平台协议字段：session_id / question（以及常见 query / prompt / content 别名）。
     */
    record ChatRequest(
            @JsonAlias("session_id") String sessionId,
            @JsonAlias({"question", "query", "prompt", "content"}) String message) {
    }

    /** 召回的商品摘要，金额单位分 */
    record ProductRef(Long productId, String name, Long priceCents, String imageUrl, Integer stock) {
    }

    /** model 用于说明本次回答来自 ollama 还是 fallback（大模型不可用时的降级） */
    record ChatResponse(String sessionId, String reply, String answer, List<ProductRef> products, String model) {
    }
}
