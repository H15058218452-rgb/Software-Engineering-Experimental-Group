package com.example.shop.controller;

import com.example.shop.auth.AcpAuthGuard;
import com.example.shop.common.AcpException;
import com.example.shop.dto.AgentFeedDtos;
import com.example.shop.service.AgentFeedService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * ACP 商品 Feed（迭代 5 · Agent.2.2）：GET /api/agent/feed?page=1&size=50。
 *
 * 鉴权与 /carts 完全同口径：Authorization: Bearer &lt;api-key&gt; + API-Version。
 * 一个 SKU 一条；size 默认 50、上限 100；越界页返回空 items 而不是报错。
 */
@RestController
@RequestMapping("/api/agent")
public class AgentFeedController {

    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_SIZE = 50;
    private static final int MAX_SIZE = 100;

    private final AcpAuthGuard acpAuthGuard;
    private final AgentFeedService agentFeedService;

    public AgentFeedController(AcpAuthGuard acpAuthGuard, AgentFeedService agentFeedService) {
        this.acpAuthGuard = acpAuthGuard;
        this.agentFeedService = agentFeedService;
    }

    @GetMapping("/feed")
    public AgentFeedDtos.FeedResponse feed(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "API-Version", required = false) String apiVersion,
            @RequestParam(value = "page", required = false) String page,
            @RequestParam(value = "size", required = false) String size) {
        acpAuthGuard.verify(authorization, apiVersion);
        int pageNo = parsePositive(page, DEFAULT_PAGE, "$.page");
        int pageSize = parsePositive(size, DEFAULT_SIZE, "$.size");
        if (pageSize > MAX_SIZE) {
            throw AcpException.invalidParams("size 不能超过 " + MAX_SIZE, "$.size");
        }
        return agentFeedService.feed(pageNo, pageSize);
    }

    private int parsePositive(String raw, int defaultValue, String param) {
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            if (value < 1) {
                throw AcpException.invalidParams("参数必须是正整数", param);
            }
            return value;
        } catch (NumberFormatException e) {
            throw AcpException.invalidParams("参数必须是正整数", param);
        }
    }
}
