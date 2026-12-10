package com.example.shop.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * ACP 幂等键（迭代 5 · 协议 §3）：保存首次响应快照，TTL 24 小时；
 * 唯一键 (scope, idem_key)，同 key 不同 body 视为冲突。
 */
@TableName("idempotency_keys")
public class IdempotencyKey {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 请求头 Idempotency-Key 原值（协议列名 key 是 MySQL 保留字，落库用 idem_key） */
    private String idemKey;
    private String scope;
    private String requestHash;
    /** null 表示首个请求仍在处理中 */
    private Integer statusCode;
    private String responseBody;
    private LocalDateTime createdAt;
    private LocalDateTime expiresAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getIdemKey() { return idemKey; }
    public void setIdemKey(String idemKey) { this.idemKey = idemKey; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public String getRequestHash() { return requestHash; }
    public void setRequestHash(String requestHash) { this.requestHash = requestHash; }
    public Integer getStatusCode() { return statusCode; }
    public void setStatusCode(Integer statusCode) { this.statusCode = statusCode; }
    public String getResponseBody() { return responseBody; }
    public void setResponseBody(String responseBody) { this.responseBody = responseBody; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
}
