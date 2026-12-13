package com.example.shop.controller;

import com.example.shop.config.AcpProperties;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ACP 发现文档（迭代 5 · Agent.1.1）：GET /.well-known/acp.json。
 *
 * 平台靠它发现能力，因此不鉴权、不要版本头；路径必须落在 /.well-known/ 下，
 * 且 endpoints 里的地址末尾不带 "/"（平台会直接拼 "/{id}"）。
 */
@RestController
public class AgentDiscoveryController {

    private final AcpProperties acpProperties;

    public AgentDiscoveryController(AcpProperties acpProperties) {
        this.acpProperties = acpProperties;
    }

    @GetMapping(value = "/.well-known/acp.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> discovery() {
        String base = trimTrailingSlash(acpProperties.getPublicBaseUrl());

        Map<String, Object> protocol = new LinkedHashMap<>();
        protocol.put("name", "acp");
        protocol.put("supported_versions", List.of(acpProperties.getApiVersion()));

        Map<String, Object> capabilities = new LinkedHashMap<>();
        capabilities.put("services", List.of("product_feed", "carts", "checkout"));

        Map<String, Object> endpoints = new LinkedHashMap<>();
        endpoints.put("product_feed", base + "/api/agent/feed");
        endpoints.put("carts", base + "/carts");
        endpoints.put("checkout_sessions", base + "/checkout_sessions");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "第6组·购物系统");
        body.put("protocol", protocol);
        body.put("transports", List.of("rest"));
        body.put("capabilities", capabilities);
        body.put("endpoints", endpoints);
        return body;
    }

    private static String trimTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
