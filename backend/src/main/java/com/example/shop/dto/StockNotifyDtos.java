package com.example.shop.dto;

import java.math.BigDecimal;

/**
 * 到货提醒相关 DTO（迭代 6 · 个性化功能 2.1）。
 */
public interface StockNotifyDtos {

    /** 订阅请求：多规格必传 skuNo，单规格可省略 */
    record SubscribeRequest(Long productId, String skuNo) {
    }

    record StockNotifyItem(Long notifyId, Long productId, String productName, String imageUrl,
                           String skuNo, String specText, BigDecimal price, Integer stock,
                           Integer productStatus, String productStatusText, Boolean available,
                           Integer status, String statusText,
                           String subscribedAt, String arrivedAt) {
    }

    record CheckResponse(Long productId, String skuNo, Boolean subscribed, Integer status,
                         String statusText, Integer stock, String arrivedAt) {
    }
}
