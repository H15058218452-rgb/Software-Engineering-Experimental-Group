-- =====================================================
-- 迭代 5 收尾：Web 购物车支持多规格 SKU
--
-- 对应问题：
--   「Web 加购 → ACP 车」链路对多规格商品是断的：
--   旧 cart 表只有 product_id，没有 sku_no，同步时只能写死 P-{productId}。
--
-- 编号说明：migration-k 已被杜美芳的 Checkout 迁移占用（checkout_session /
--           order.checkout_session_id / order_item.sku_no），本脚本使用 migration-l。
--
-- 本脚本只做 Web 旧购物车表的兼容改造，不动 acp_cart / sku 结构：
--   1. cart 增加 sku_no（旧数据先留空，按下面规则回填）；
--   2. 唯一键由 (buyer_id, product_id) 调整为 (buyer_id, product_id, sku_no)，
--      允许同一商品的不同规格各占一行；
--   3. 旧数据回填：
--      - 商品只有一个在售 SKU → 回填该 SKU；
--      - 商品完全没有 SKU 行（迁移前遗留）→ 回填 P-{productId}；
--      - 多规格且无法判断的旧行保留 NULL，由业务层提示重新选规格，不生成假 SKU。
--
-- 幂等：只用 information_schema 判断 + PREPARE，可重复执行，不使用 DELIMITER。
-- =====================================================

USE shop;

-- ---------- 1. cart 增加 sku_no ----------
SET @ddl = (SELECT IF(COUNT(*) = 0,
        'ALTER TABLE cart ADD COLUMN sku_no VARCHAR(64) NULL COMMENT ''所选 SKU 编码；NULL=旧数据未定规格'' AFTER product_id',
        'DO 0')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cart' AND COLUMN_NAME = 'sku_no');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 2. 唯一键调整：同一商品允许多个规格行 ----------
SET @ddl = (SELECT IF(COUNT(*) > 0,
        'ALTER TABLE cart DROP INDEX uk_cart_buyer_product',
        'DO 0')
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cart' AND INDEX_NAME = 'uk_cart_buyer_product');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
        'ALTER TABLE cart ADD UNIQUE KEY uk_cart_buyer_product_sku (buyer_id, product_id, sku_no)',
        'DO 0')
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cart' AND INDEX_NAME = 'uk_cart_buyer_product_sku');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 3. 旧数据回填 ----------

-- 3.1 商品只有一个在售 SKU（默认 SKU 或唯一变体）→ 直接回填
UPDATE cart c
JOIN (SELECT product_id, MIN(sku_no) AS sku_no
      FROM sku
      WHERE status = 0
      GROUP BY product_id
      HAVING COUNT(*) = 1) s ON s.product_id = c.product_id
SET c.sku_no = s.sku_no
WHERE c.sku_no IS NULL;

-- 3.2 商品完全没有 SKU 行（迭代 5 迁移前遗留）→ 用 P-{productId} 兜底
UPDATE cart c
SET c.sku_no = CONCAT('P-', c.product_id)
WHERE c.sku_no IS NULL
  AND NOT EXISTS (SELECT 1 FROM sku s WHERE s.product_id = c.product_id);

-- 3.3 多规格且无法判断的旧行保留 NULL：
--     业务层加购/结算会提示重新选择规格，同步 ACP 车时跳过，不再写假 SKU。
