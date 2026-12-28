package com.example.shop.dto;

import java.util.List;

/**
 * 收藏分组相关 DTO（迭代 6 · 个性化功能 1.2）。
 * 名称校验放在 Service 里做，以便返回契约约定的具体文案。
 */
public interface FavoriteGroupDtos {

    /** 新建 / 重命名分组请求，name 为 null 或空白时由 Service 报 40001 */
    record GroupNameRequest(String name) {
    }

    /** 移动收藏到分组；groupId 为 null 表示移到未分组 */
    record MoveGroupRequest(Long groupId) {
    }

    record FavoriteGroupItem(Long groupId, String name, Integer favoriteCount, Integer sortOrder,
                             String createdAt, String updatedAt) {
    }

    /** 分组概览：不返回虚拟的「全部」「未分组」，只给计数 */
    record FavoriteGroupOverview(Integer totalCount, Integer ungroupedCount, Integer priceDroppedCount,
                                 List<FavoriteGroupItem> list) {
    }
}
