package com.example.shop.controller;

import com.example.shop.auth.JwtUtil;
import com.example.shop.common.ApiResponse;
import com.example.shop.common.ErrorCode;
import com.example.shop.dto.AgentChatDtos;
import com.example.shop.service.AgentChatService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 商家智能体 Chat 接口（阶段4 · 22783）。
 * 仅登录买家可用（合规：不对公网匿名用户提供生成式 AI 服务）：
 * 未携带/无效/非买家 token 时返回 HTTP 401，响应体仍为统一的 { code: 40101, message: "未登录" }。
 */
@RestController
@RequestMapping("/api/agent")
public class AgentChatController {

    private final AgentChatService agentChatService;
    private final JwtUtil jwtUtil;

    public AgentChatController(AgentChatService agentChatService, JwtUtil jwtUtil) {
        this.agentChatService = agentChatService;
        this.jwtUtil = jwtUtil;
    }

    @PostMapping("/chat")
    public ResponseEntity<ApiResponse<AgentChatDtos.ChatResponse>> chat(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody AgentChatDtos.ChatRequest req) {
        if (resolveBuyerId(authorization) == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.fail(ErrorCode.UNAUTHORIZED));
        }
        return ResponseEntity.ok(ApiResponse.ok(agentChatService.chat(req)));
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
}
