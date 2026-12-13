package com.example.shop.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * ACP 结算会话（迭代 5 · A3-x）：三态 in_progress → completed / canceled，终态不可推进。
 * 明细、合计、提示均以 JSON 快照存储，作为智能体「不猜状态」的权威依据。
 */
@TableName("checkout_session")
public class CheckoutSession {
    /** 会话ID，cs_yyyyMMdd_####，由服务端生成，非自增 */
    @TableId(type = IdType.INPUT)
    private String id;
    private String status;
    private String currency;
    private String buyerId;
    private String buyerName;
    private String lineItemsJson;
    private String totalsJson;
    private String messagesJson;
    private Long orderId;
    /** 会话有效期：创建时 +24h，过期后任何读取都返回 404 SESSION_NOT_FOUND */
    private LocalDateTime expiresAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public String getBuyerId() { return buyerId; }
    public void setBuyerId(String buyerId) { this.buyerId = buyerId; }
    public String getBuyerName() { return buyerName; }
    public void setBuyerName(String buyerName) { this.buyerName = buyerName; }
    public String getLineItemsJson() { return lineItemsJson; }
    public void setLineItemsJson(String lineItemsJson) { this.lineItemsJson = lineItemsJson; }
    public String getTotalsJson() { return totalsJson; }
    public void setTotalsJson(String totalsJson) { this.totalsJson = totalsJson; }
    public String getMessagesJson() { return messagesJson; }
    public void setMessagesJson(String messagesJson) { this.messagesJson = messagesJson; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
