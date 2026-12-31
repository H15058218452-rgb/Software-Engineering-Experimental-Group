package com.example.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.shop.client.LlmClient;
import com.example.shop.common.BizException;
import com.example.shop.dto.AgentChatDtos;
import com.example.shop.entity.Product;
import com.example.shop.enums.ProductStatus;
import com.example.shop.mapper.ProductMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 商家智能体服务（阶段4 · 22783）：
 * 先用商品表做轻量 RAG 召回，再把召回结果作为上下文交给大模型；
 * 大模型不可用时降级为规则回复，保证演示环境（未装 Ollama）也能出结果。
 */
@Service
public class AgentChatService {

    /** 每个会话最多保留的历史消息条数（user + assistant 各算一条） */
    private static final int MAX_HISTORY = 16;
    private static final int RECALL_LIMIT = 5;

    private final ProductMapper productMapper;
    private final LlmClient llmClient;
    private final Map<String, Deque<Map<String, String>>> sessions = new ConcurrentHashMap<>();

    public AgentChatService(ProductMapper productMapper, LlmClient llmClient) {
        this.productMapper = productMapper;
        this.llmClient = llmClient;
    }

    public AgentChatDtos.ChatResponse chat(AgentChatDtos.ChatRequest req) {
        String sessionId = (req.sessionId() == null || req.sessionId().isBlank())
                ? UUID.randomUUID().toString()
                : req.sessionId();
        List<Product> recalled = recall(req.message());
        Deque<Map<String, String>> history = sessions.computeIfAbsent(sessionId, k -> new ArrayDeque<>());

        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", systemPrompt(recalled)));
        synchronized (history) {
            messages.addAll(history);
        }
        messages.add(Map.of("role", "user", "content", req.message()));

        String reply;
        String model;
        try {
            reply = llmClient.chat(messages);
            model = llmClient.modelName();
        } catch (BizException e) {
            reply = fallbackReply(recalled);
            model = "fallback";
        }

        synchronized (history) {
            history.addLast(Map.of("role", "user", "content", req.message()));
            history.addLast(Map.of("role", "assistant", "content", reply));
            while (history.size() > MAX_HISTORY) {
                history.removeFirst();
            }
        }
        return new AgentChatDtos.ChatResponse(sessionId, reply, reply, toRefs(recalled), model);
    }

    /** 轻量 RAG：按商品名/描述模糊匹配，匹配不到时回退到最近上架的 5 件商品 */
    private List<Product> recall(String message) {
        String raw = message == null ? "" : message.trim();
        final String keyword = raw.length() > 30 ? raw.substring(0, 30) : raw;
        if (!keyword.isBlank()) {
            List<Product> matched = productMapper.selectList(new LambdaQueryWrapper<Product>()
                    .eq(Product::getStatus, ProductStatus.ON_SALE.getCode())
                    .and(w -> w.like(Product::getName, keyword).or().like(Product::getDescription, keyword))
                    .orderByDesc(Product::getCreatedAt)
                    .last("LIMIT " + RECALL_LIMIT));
            if (!matched.isEmpty()) {
                return matched;
            }
        }
        Page<Product> page = productMapper.selectPage(new Page<>(1, RECALL_LIMIT),
                new LambdaQueryWrapper<Product>()
                        .eq(Product::getStatus, ProductStatus.ON_SALE.getCode())
                        .orderByDesc(Product::getCreatedAt)
                        .orderByDesc(Product::getId));
        return page.getRecords();
    }

    private String systemPrompt(List<Product> recalled) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是校园二手商城的商家智能体。请只依据下面提供的在售商品资料回答，")
          .append("不得编造商品、价格或库存；资料不足时请明确说不知道。回答用中文，控制在 150 字以内。\n\n商品资料：\n");
        if (recalled.isEmpty()) {
            sb.append("（当前没有在售商品）\n");
        }
        for (Product p : recalled) {
            sb.append("- ").append(p.getName())
              .append("｜价格 ").append(p.getPrice() == null ? "未知" : p.getPrice().toPlainString()).append(" 元")
              .append("｜库存 ").append(p.getStock() == null ? 0 : p.getStock())
              .append("｜商品ID ").append(p.getId());
            String desc = plain(p.getDescription());
            if (!desc.isBlank()) {
                sb.append("｜简介 ").append(desc.length() > 80 ? desc.substring(0, 80) : desc);
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** 大模型不可用时的降级回复：直接播报召回结果 */
    private String fallbackReply(List<Product> recalled) {
        if (recalled.isEmpty()) {
            return "大模型服务暂时不可用，当前也还没有在售商品，稍后再试试吧。";
        }
        StringBuilder sb = new StringBuilder("大模型服务暂时不可用，先给你看看当前在售的商品：");
        for (Product p : recalled) {
            sb.append(' ').append(p.getName());
            if (p.getPrice() != null) {
                sb.append('（').append(p.getPrice().toPlainString()).append(" 元）");
            }
            sb.append('；');
        }
        return sb.toString();
    }

    private List<AgentChatDtos.ProductRef> toRefs(List<Product> products) {
        return products.stream()
                .map(p -> new AgentChatDtos.ProductRef(
                        p.getId(),
                        p.getName(),
                        p.getPrice() == null ? null
                                : p.getPrice().multiply(BigDecimal.valueOf(100))
                                        .setScale(0, RoundingMode.HALF_UP).longValue(),
                        p.getImageUrl(),
                        p.getStock()))
                .toList();
    }

    /** 富文本描述转纯文本，避免把 HTML 塞进提示词 */
    private String plain(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        return html.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
    }
}
