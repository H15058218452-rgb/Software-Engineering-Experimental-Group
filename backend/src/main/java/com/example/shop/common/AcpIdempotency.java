package com.example.shop.common;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.shop.entity.IdempotencyKey;
import com.example.shop.mapper.IdempotencyKeyMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;

/**
 * ACP 幂等封装（协议 §3 / AX-3）：scope + Idempotency-Key 唯一，
 * 同键同请求体回放首次响应，同键不同体返回 409。
 * Cart 侧历史实现保持不变，Checkout 使用本类，逻辑与 Cart 完全一致。
 */
@Component
public class AcpIdempotency {

    /** 命中的幂等记录：statusCode 为空表示首次请求仍在处理中 */
    public record Hit(int statusCode, String body) {
    }

    private final IdempotencyKeyMapper idempotencyKeyMapper;
    private final ObjectMapper objectMapper;

    public AcpIdempotency(IdempotencyKeyMapper idempotencyKeyMapper, ObjectMapper objectMapper) {
        this.idempotencyKeyMapper = idempotencyKeyMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 抢占幂等键。返回 null 表示首次请求，可继续执行业务；
     * 返回 Hit 表示命中已有记录，调用方应直接回放。
     */
    public Hit begin(String scope, String key, Object body) {
        if (key == null || key.isBlank()) {
            throw AcpException.invalidParams("缺少 Idempotency-Key 请求头", "$.header.Idempotency-Key");
        }
        String normalized = key.trim();
        if (normalized.length() > 255) {
            throw AcpException.invalidParams("Idempotency-Key 长度不能超过 255", "$.header.Idempotency-Key");
        }
        String hash = sha256(toJson(body));
        LocalDateTime now = LocalDateTime.now();
        IdempotencyKey existing = idempotencyKeyMapper.selectOne(new LambdaQueryWrapper<IdempotencyKey>()
                .eq(IdempotencyKey::getScope, scope)
                .eq(IdempotencyKey::getIdemKey, normalized));
        if (existing != null) {
            if (existing.getExpiresAt() != null && existing.getExpiresAt().isBefore(now)) {
                idempotencyKeyMapper.deleteById(existing.getId());
            } else {
                if (!hash.equals(existing.getRequestHash())) {
                    throw AcpException.idempotencyConflict("Idempotency-Key 已用于不同请求");
                }
                if (existing.getStatusCode() == null) {
                    throw AcpException.idempotencyConflict("相同 Idempotency-Key 的请求正在处理中");
                }
                return new Hit(existing.getStatusCode(), existing.getResponseBody());
            }
        }
        IdempotencyKey row = new IdempotencyKey();
        row.setIdemKey(normalized);
        row.setScope(scope);
        row.setRequestHash(hash);
        row.setCreatedAt(now);
        row.setExpiresAt(now.plusHours(24));
        try {
            idempotencyKeyMapper.insert(row);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw AcpException.idempotencyConflict("相同 Idempotency-Key 的请求正在处理中");
        }
        return null;
    }

    /** 业务成功后写回首次响应，供后续同键请求回放；405 只记状态码不记 body。 */
    public void mark(String scope, String key, int statusCode, String body) {
        IdempotencyKey existing = idempotencyKeyMapper.selectOne(new LambdaQueryWrapper<IdempotencyKey>()
                .eq(IdempotencyKey::getScope, scope)
                .eq(IdempotencyKey::getIdemKey, key.trim()));
        if (existing == null) {
            return;
        }
        existing.setStatusCode(statusCode);
        existing.setResponseBody(body);
        idempotencyKeyMapper.updateById(existing);
    }

    private String toJson(Object body) {
        if (body == null) {
            return "";
        }
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw AcpException.internalError("请求体序列化失败");
        }
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw AcpException.internalError("SHA-256 不可用");
        }
    }
}
