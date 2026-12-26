package com.example.shop.controller;

import com.example.shop.auth.JwtUtil;
import com.example.shop.common.ApiResponse;
import com.example.shop.common.BizException;
import com.example.shop.common.ErrorCode;
import com.example.shop.dto.AgentChatDtos;
import com.example.shop.service.AgentChatService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 商家智能体 Chat 接口（阶段4 · 22783）。
 * 仅登录买家可用：未登录或 token 失效一律 40101，避免公网匿名用户使用生成式 AI 服务。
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
    public ApiResponse<AgentChatDtos.ChatResponse> chat(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody AgentChatDtos.ChatRequest req) {
        requireBuyerId(authorization);
        return ApiResponse.ok(agentChatService.chat(req));
    }

    /** Chat 接口要求登录，未携带或失效一律 40101（与购物车同口径） */
    private Long requireBuyerId(String authorization) {
        Long buyerId = null;
        if (authorization != null && authorization.startsWith("Bearer ")) {
            buyerId = jwtUtil.parse(authorization.substring(7));
        }
        if (buyerId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return buyerId;
    }
}
