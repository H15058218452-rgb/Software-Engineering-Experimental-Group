package com.example.shop.auth;

import com.example.shop.common.AcpException;
import com.example.shop.config.AcpProperties;
import org.springframework.stereotype.Component;

/**
 * ACP 公共头校验（迭代 5 · Agent.1.2）：所有对外接口统一口径。
 *
 * 校验顺序与协议一致：
 * 1. 缺 Bearer 或 key 不匹配 → 401 UNAUTHORIZED；
 * 2. 缺 API-Version / 版本不支持 → 400 INVALID_PARAMS。
 *
 * /carts 与 /api/agent/feed 共用本类，避免两套实现漂移。
 */
@Component
public class AcpAuthGuard {

    private final AcpProperties acpProperties;

    public AcpAuthGuard(AcpProperties acpProperties) {
        this.acpProperties = acpProperties;
    }

    public void verify(String authorization, String apiVersion) {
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
}
