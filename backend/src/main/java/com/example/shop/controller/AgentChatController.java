package com.example.shop.controller;

import com.example.shop.auth.JwtUtil;
import com.example.shop.common.ApiResponse;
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
 * 登录态可选：带 token 时按买家身份记录上下文，不带也允许匿名问答（便于平台侧联调）。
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
        resolveBuyerId(authorization);
        return ApiResponse.ok(agentChatService.chat(req));
    }

    /** 仅用于校验 token 是否有效；无 token 时返回 null，不强制登录 */
    private Long resolveBuyerId(String authorization) {
        if (authorization != null && authorization.startsWith("Bearer ")) {
            return jwtUtil.parse(authorization.substring(7));
        }
        return null;
    }
}
