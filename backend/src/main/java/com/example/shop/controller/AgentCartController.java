package com.example.shop.controller;

import com.example.shop.common.AcpException;
import com.example.shop.config.AcpProperties;
import com.example.shop.dto.AgentCartDtos;
import com.example.shop.service.AgentCartService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * ACP Cart 4 端点（迭代 5 · 22778）：
 * POST /carts、GET /carts/{id}、PUT /carts/{id}、POST /carts/{id}/cancel（协议没有 DELETE）。
 *
 * 鉴权：Authorization: Bearer <api-key>；
 * 版本：API-Version: 2026-11-19；
 * 幂等：POST 必带 Idempotency-Key，命中回放并返回 Idempotent-Replayed: true。
 */
@RestController
@RequestMapping("/carts")
public class AgentCartController {

    private final AgentCartService agentCartService;
    private final AcpProperties acpProperties;

    public AgentCartController(AgentCartService agentCartService, AcpProperties acpProperties) {
        this.agentCartService = agentCartService;
        this.acpProperties = acpProperties;
    }

    /** 建车：201；金额服务端按 SKU 现价重算 */
    @PostMapping
    public ResponseEntity<?> create(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "API-Version", required = false) String apiVersion,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) AgentCartDtos.CreateCartRequest req) {
        verify(authorization, apiVersion);
        return result(agentCartService.create(idempotencyKey, req));
    }

    /** 查车：过期 / 已取消 / 不存在 → 404 CART_NOT_FOUND */
    @GetMapping("/{cartId}")
    public ResponseEntity<?> get(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "API-Version", required = false) String apiVersion,
            @PathVariable String cartId) {
        verify(authorization, apiVersion);
        return ResponseEntity.ok(agentCartService.get(cartId));
    }

    /** 改车：全量替换 line_items，totals 重算 */
    @PutMapping("/{cartId}")
    public ResponseEntity<?> replace(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "API-Version", required = false) String apiVersion,
            @PathVariable String cartId,
            @RequestBody(required = false) AgentCartDtos.ReplaceCartRequest req) {
        verify(authorization, apiVersion);
        return ResponseEntity.ok(agentCartService.replace(cartId, req));
    }

    /** 取消：200 status=canceled；重复取消 → 405 无 body */
    @PostMapping("/{cartId}/cancel")
    public ResponseEntity<?> cancel(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "API-Version", required = false) String apiVersion,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable String cartId) {
        verify(authorization, apiVersion);
        return result(agentCartService.cancel(idempotencyKey, cartId));
    }

    /** 公共头校验：Bearer API Key + API-Version，顺序与协议一致（先 401 后 400）。 */
    private void verify(String authorization, String apiVersion) {
        if (authorization == null
                || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw AcpException.unauthorized("缺少 Bearer API Key");
        }
        String key = authorization.substring(7).trim();
        if (!acpProperties.getApiKey().equals(key)) {
            throw AcpException.unauthorized("API Key 无效");
        }
        if (apiVersion == null || apiVersion.isBlank()) {
            throw AcpException.invalidParams("缺少 API-Version 请求头", "$.header.API-Version");
        }
        if (!acpProperties.getApiVersion().equals(apiVersion.trim())) {
            throw AcpException.invalidParams("不支持的 API-Version：" + apiVersion,
                    "$.header.API-Version");
        }
    }

    /** 幂等回放时补 Idempotent-Replayed 头；405 只返回状态码不带 body。 */
    private ResponseEntity<?> result(AgentCartService.AcpResult result) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(result.status());
        if (result.replayed()) {
            builder.header("Idempotent-Replayed", "true");
        }
        if (result.body() == null) {
            return builder.build();
        }
        return builder.contentType(MediaType.APPLICATION_JSON).body(result.body());
    }
}
