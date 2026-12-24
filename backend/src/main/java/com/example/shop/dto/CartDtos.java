package com.example.shop.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 购物车相关 DTO（需求 B2-1 / B2 购物车接口）。
 */
public interface CartDtos {

    /**
     * 加入购物车：quantity 缺省为 1；
     * 多规格商品必须带 skuNo，单规格商品可省略（后端自动选唯一 SKU）。
     */
    record AddRequest(
            @NotNull(message = "商品ID不能为空") Long productId,
            @NotNull(message = "数量不能为空") @Min(value = 1, message = "数量至少为1") Integer quantity,
            @Size(max = 64, message = "SKU 编码最多 64 位") String skuNo) {
    }

    /** 修改购物车项：数量与勾选状态至少传一项；多规格商品需带 skuNo 定位具体规格 */
    record UpdateRequest(
            @Min(value = 1, message = "数量至少为1") Integer quantity,
            Integer selected,
            @Size(max = 64, message = "SKU 编码最多 64 位") String skuNo) {
    }

    /**
     * 购物车行：含商品快照信息，available 表示当前是否可下单。
     * acpCartId 是 Web 车对应的 ACP cart_id（cart_ 开头），前端只需持久化它，
     * 智能体用 GET /carts/{acpCartId} 读取同一批商品行。
     */
    record CartItem(Long cartId, Long productId, String skuNo, Map<String, String> specJson,
                    String productName, String imageUrl,
                    BigDecimal price, Integer stock, Integer quantity, Boolean selected,
                    BigDecimal subtotal, Integer productStatus, String productStatusText,
                    Boolean available, String acpCartId) {
    }

    /** 购物车列表：合计只统计已勾选项 */
    record CartListResponse(List<CartItem> items, Integer itemCount, Integer totalQuantity,
                            BigDecimal selectedAmount, Integer selectedCount, String acpCartId) {
    }

    /** 购物车转收藏：productIds 为空时默认取已勾选的商品 */
    record ToFavoriteRequest(List<Long> productIds) {
    }

    record ToFavoriteResponse(Integer moved, Integer skipped) {
    }

    /** 结算前校验：productIds 为空时默认校验全部购物车项 */
    record CheckoutCheckRequest(List<Long> productIds) {
    }

    record CheckoutCheckItem(Long productId, String productName, Integer quantity,
                             Integer stock, Boolean enough, String reason) {
    }

    record CheckoutCheckResponse(Boolean allEnough, List<CheckoutCheckItem> items) {
    }
}
