package com.example.shop.mapper;

import com.example.shop.dto.AgentFeedRow;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * ACP Feed 专用查询（迭代 5 · Agent.2.2）。
 *
 * 过滤口径固定为 product.status=0 且 sku.status=0（在售商品 + 在售 SKU），
 * 按商品更新时间倒序、同商品内按 SKU id 升序，保证分页稳定。
 */
public interface AgentFeedMapper {

    @Select("SELECT s.sku_no         AS skuNo, "
            + "       s.spec_json      AS specJson, "
            + "       s.price          AS price, "
            + "       s.stock          AS stock, "
            + "       p.id             AS productId, "
            + "       p.name           AS productName, "
            + "       p.description    AS description, "
            + "       p.images_json    AS imagesJson, "
            + "       p.image_url      AS imageUrl, "
            + "       p.category_id    AS categoryId "
            + "FROM sku s "
            + "JOIN product p ON p.id = s.product_id "
            + "WHERE p.status = 0 AND s.status = 0 "
            + "ORDER BY p.updated_at DESC, s.id ASC "
            + "LIMIT #{offset}, #{limit}")
    List<AgentFeedRow> selectPage(@Param("offset") int offset, @Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM sku s JOIN product p ON p.id = s.product_id "
            + "WHERE p.status = 0 AND s.status = 0")
    long countOnSale();
}
