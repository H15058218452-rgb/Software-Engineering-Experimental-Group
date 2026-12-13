package com.example.shop.controller;

import com.example.shop.auth.AcpAuthGuard;
import com.example.shop.dto.AgentCheckoutDtos;
import com.example.shop.service.AgentCheckoutService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * ACP Checkout 五端点（迭代 5 · A3-1 ~ A3-5）。
 *
 * 鉴权与 /carts、/api/agent/feed 完全一致（Bearer API Key + API-Version）；
 * 所有 POST 必带 Idempotency-Key，命中回放时补 Idempotent-Replayed 头；
 * 405 只返回状态码不带 body（协议要求）。
 */
@RestController
@RequestMapping("/checkout_sessions")
public class AgentCheckoutController {

    private final AgentCheckoutService checkoutService;
    private final AcpAuthGuard acpAuthGuard;
    private final ObjectMapper objectMapper;

    public AgentCheckoutController(AgentCheckoutService checkoutService, AcpAuthGuard acpAuthGuard,
                                   ObjectMapper objectMapper) {
        this.checkoutService = checkoutService;
        this.acpAuthGuard = acpAuthGuard;
        this.objectMapper = objectMapper;
    }

    /** A3-1 创建结算会话，201 Created */
    @PostMapping
    public ResponseEntity<String> create(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "API-Version", required = false) String apiVersion,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) AgentCheckoutDtos.CreateSessionRequest request) {
        acpAuthGuard.verify(authorization, apiVersion);
        return toResponse(checkoutService.create(idempotencyKey, request));
    }

    /** A3-3 检索会话：返回服务端权威状态（终态同样只读返回） */
    @GetMapping("/{id}")
    public ResponseEntity<String> get(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "API-Version", required = false) String apiVersion,
            @PathVariable("id") String id) {
        acpAuthGuard.verify(authorization, apiVersion);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(toJson(checkoutService.get(id)));
    }

    /** A3-2 更新会话：全量替换明细，200 OK；终态 405 无 body */
    @PostMapping("/{id}")
    public ResponseEntity<String> replace(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "API-Version", required = false) String apiVersion,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable("id") String id,
            @RequestBody(required = false) AgentCheckoutDtos.UpdateSessionRequest request) {
        acpAuthGuard.verify(authorization, apiVersion);
        return toResponse(checkoutService.replace(idempotencyKey, id, request));
    }

    /** A3-4 完成下单：库存 CAS 扣减 + 建单，返回含 order 的会话视图 */
    @PostMapping("/{id}/complete")
    public ResponseEntity<String> complete(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "API-Version", required = false) String apiVersion,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable("id") String id,
            @RequestBody(required = false) AgentCheckoutDtos.CompleteRequest request) {
        acpAuthGuard.verify(authorization, apiVersion);
        return toResponse(checkoutService.complete(idempotencyKey, id, request));
    }

    /** A3-5 取消会话：200 OK；已完成或已取消 405 无 body */
    @PostMapping("/{id}/cancel")
    public ResponseEntity<String> cancel(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "API-Version", required = false) String apiVersion,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable("id") String id) {
        acpAuthGuard.verify(authorization, apiVersion);
        return toResponse(checkoutService.cancel(idempotencyKey, id));
    }

    private ResponseEntity<String> toResponse(AgentCheckoutService.AcpResult result) {
        if (result.status() == 405 || result.body() == null) {
            return ResponseEntity.status(result.status()).build();
        }
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(result.status())
                .contentType(MediaType.APPLICATION_JSON);
        if (result.replayed()) {
            builder.header("Idempotent-Replayed", "true");
        }
        return builder.body(result.body());
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("响应序列化失败", e);
        }
    }
}
