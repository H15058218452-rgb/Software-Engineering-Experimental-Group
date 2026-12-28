package com.example.shop.dto;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * 收藏夹相关 DTO（需求 B2-2 收藏夹基础接口）。
 */
public interface FavoriteDtos {

    record AddRequest(@NotNull(message = "商品ID不能为空") Long productId, Long groupId) {
    }

    /**
     * 收藏项：前 9 个字段为既有口径，后 5 个为迭代 6 新增（分组 + 降价）。
     * snapshotPrice / priceDropAmount 在快照缺失或未降价时为 null。
     */
    record FavoriteItem(Long favoriteId, Long productId, String productName, String imageUrl,
                        BigDecimal price, Integer productStatus, String productStatusText,
                        Boolean available, String createdAt,
                        Long groupId, String groupName, BigDecimal snapshotPrice,
                        Boolean priceDropped, BigDecimal priceDropAmount) {
    }
}
