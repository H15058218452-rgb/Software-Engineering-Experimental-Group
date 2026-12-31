package com.example.shop.controller;

import com.example.shop.auth.JwtUtil;
import com.example.shop.common.ErrorCode;
import com.example.shop.config.AcpProperties;
import com.example.shop.dto.AgentChatDtos;
import com.example.shop.service.AgentChatService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 商家智能体 Chat 接口（阶段4 · 22783）。
 * 鉴权：登录买家 JWT（买家端问答）或平台 ACP API Key（商家智能体接入）均可调用；
 * 公网匿名请求（不带凭证或凭证无效）一律返回 HTTP 401，响应体为统一 { code: 40101, message: "未登录" }。
 * 协议兼容：平台调用请求体为 { session_id, question, context }，响应顶层需返回 { answer }；
 * 买家端仍读取 data.reply / data.sessionId / data.products，因此同时保留统一响应包装字段。
 */
@RestController
@RequestMapping("/api/agent")
public class AgentChatController {

    private final AgentChatService agentChatService;
    private final JwtUtil jwtUtil;
    private final AcpProperties acpProperties;

    public AgentChatController(AgentChatService agentChatService, JwtUtil jwtUtil, AcpProperties acpProperties) {
        this.agentChatService = agentChatService;
        this.jwtUtil = jwtUtil;
        this.acpProperties = acpProperties;
    }

    @PostMapping("/chat")
    public ResponseEntity<Map<String, Object>> chat(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody(required = false) AgentChatDtos.ChatRequest req) {
        boolean buyerAuthenticated = resolveBuyerId(authorization) != null;
        boolean platformAuthenticated = isValidAcpKey(authorization);
        if (!buyerAuthenticated && !platformAuthenticated) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(errorBody(ErrorCode.UNAUTHORIZED));
        }

        AgentChatDtos.ChatRequest request = normalizeRequest(req);
        if (request.message() == null || request.message().isBlank()) {
            if (platformAuthenticated) {
                // 平台连通性探测可能发送空问题，直接返回带 answer 的兜底回答，不触发大模型调用
                String sessionId = (request.sessionId() == null || request.sessionId().isBlank())
                        ? UUID.randomUUID().toString()
                        : request.sessionId();
                AgentChatDtos.ChatResponse fallback = new AgentChatDtos.ChatResponse(
                        sessionId, "您好，我是商城智能体，请告诉我您想咨询的商品问题。",
                        "您好，我是商城智能体，请告诉我您想咨询的商品问题。", List.of(), "fallback");
                return ResponseEntity.ok(successBody(fallback));
            }
            return ResponseEntity.ok(errorBody(ErrorCode.PARAM_ERROR));
        }
        return ResponseEntity.ok(successBody(agentChatService.chat(request)));
    }

    private AgentChatDtos.ChatRequest normalizeRequest(AgentChatDtos.ChatRequest req) {
        if (req != null) {
            return req;
        }
        return new AgentChatDtos.ChatRequest(null, null);
    }

    private Map<String, Object> successBody(AgentChatDtos.ChatResponse response) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("answer", response.reply());
        body.put("code", ErrorCode.OK.getCode());
        body.put("message", ErrorCode.OK.getMessage());
        body.put("data", response);
        return body;
    }

    private Map<String, Object> errorBody(ErrorCode errorCode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", errorCode.getCode());
        body.put("message", errorCode.getMessage());
        body.put("data", null);
        return body;
    }

    /** 仅有效买家 token 放行；无 token、token 失效或非买家角色一律返回 null */
    private Long resolveBuyerId(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return null;
        }
        String token = authorization.substring("Bearer ".length()).trim();
        Long buyerId = jwtUtil.parse(token);
        if (buyerId == null || !JwtUtil.ROLE_BUYER.equals(jwtUtil.parseRole(token))) {
            return null;
        }
        return buyerId;
    }

    /** 平台 ACP API Key：Authorization: Bearer <acp.api-key> */
    private boolean isValidAcpKey(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return false;
        }
        String token = authorization.substring(7).trim();
        String apiKey = acpProperties.getApiKey();
        return apiKey != null && !apiKey.isBlank() && apiKey.equals(token);
    }
}
