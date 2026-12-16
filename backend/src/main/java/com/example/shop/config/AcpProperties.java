package com.example.shop.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * ACP 接入配置（迭代 5 · 阶段2）：API Key、协议版本、公网地址与购物车 TTL。
 * 部署时用环境变量覆盖，本地默认值仅用于演示与联调。
 */
@Component
@ConfigurationProperties(prefix = "acp")
public class AcpProperties {

    /** 平台登记用 API Key，请求头格式 Authorization: Bearer <api-key> */
    private String apiKey = "sk-acp-group6-demo";
    /** 协议版本，请求头 API-Version 必须一致 */
    private String apiVersion = "2026-11-19";
    /** ACP 服务对外地址（后端），用于拼 acp.json endpoints 与 links[].href */
    private String publicBaseUrl = "http://localhost:8080";
    /** 买家端页面地址（前端），用于拼订单 permalink_url，后端无 /orders 页面路由 */
    private String webBaseUrl = "http://localhost:5173";
    /** 购物车 TTL（天），过期后 GET 返回 404 CART_NOT_FOUND */
    private int cartTtlDays = 7;
    /** 结算会话 TTL（小时），过期后读取返回 404 SESSION_NOT_FOUND */
    private int checkoutTtlHours = 24;

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }
    public String getApiVersion() { return apiVersion; }
    public void setApiVersion(String apiVersion) { this.apiVersion = apiVersion; }
    public String getPublicBaseUrl() { return publicBaseUrl; }
    public void setPublicBaseUrl(String publicBaseUrl) { this.publicBaseUrl = publicBaseUrl; }
    public String getWebBaseUrl() { return webBaseUrl; }
    public void setWebBaseUrl(String webBaseUrl) { this.webBaseUrl = webBaseUrl; }
    public int getCartTtlDays() { return cartTtlDays; }
    public void setCartTtlDays(int cartTtlDays) { this.cartTtlDays = cartTtlDays; }
    public int getCheckoutTtlHours() { return checkoutTtlHours; }
    public void setCheckoutTtlHours(int checkoutTtlHours) { this.checkoutTtlHours = checkoutTtlHours; }
}
