package com.example.shop.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/**
 * 商家智能体 Chat DTO（阶段4 · 22783）。
 */
public interface AgentChatDtos {

    /** sessionId 不传时由服务端生成，多轮对话沿用同一个即可 */
    record ChatRequest(String sessionId, @NotBlank(message = "提问内容不能为空") String message) {
    }

    /** 召回的商品摘要，金额单位分 */
    record ProductRef(Long productId, String name, Long priceCents, String imageUrl, Integer stock) {
    }

    /** model 用于说明本次回答来自 ollama 还是 fallback（大模型不可用时的降级） */
    record ChatResponse(String sessionId, String reply, String answer, List<ProductRef> products, String model) {
    }
}
