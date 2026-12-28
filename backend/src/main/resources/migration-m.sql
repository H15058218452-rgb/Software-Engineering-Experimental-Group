-- =====================================================
-- 迭代 6 · 个性化功能（收藏夹升级 + 补货提醒）
--
-- 本脚本只做表结构变更，业务逻辑在 FavoriteGroupService / StockNotifyService 内：
--   1. 新表 favorite_group：收藏分组，唯一键 (buyer_id, name)；
--   2. 新表 stock_notify：到货提醒订阅，唯一键 (buyer_id, sku_no)；
--   3. favorite 增加 group_id（NULL=未分组）与 snapshot_price（收藏时价格快照）；
--   4. 旧收藏回填 snapshot_price = 当前 product.price。
--
-- 幂等：建表用 CREATE TABLE IF NOT EXISTS，列/索引用 information_schema 判断后动态执行，
--       回填带 WHERE snapshot_price IS NULL，可重复执行。
-- =====================================================

USE shop;

-- ---------- 1. 收藏分组 ----------
CREATE TABLE IF NOT EXISTS favorite_group (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    buyer_id   BIGINT      NOT NULL COMMENT '所属买家ID',
    name       VARCHAR(20) NOT NULL COMMENT '分组名称',
    sort_order INT         NOT NULL DEFAULT 0 COMMENT '排序值，本期固定 0',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_favorite_group_buyer_name (buyer_id, name),
    KEY idx_favorite_group_buyer (buyer_id, sort_order)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '收藏分组表';

-- ---------- 2. 到货提醒订阅 ----------
CREATE TABLE IF NOT EXISTS stock_notify (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    buyer_id    BIGINT      NOT NULL COMMENT '所属买家ID',
    product_id  BIGINT      NOT NULL COMMENT '商品ID',
    sku_no      VARCHAR(64) NOT NULL COMMENT 'SKU 编码，旧商品用 P-{productId}',
    status      TINYINT     NOT NULL DEFAULT 0 COMMENT '0待到货 1已到货',
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    notified_at DATETIME(3) NULL COMMENT '置为已到货的时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_stock_notify_buyer_sku (buyer_id, sku_no),
    KEY idx_stock_notify_sku_status (sku_no, status),
    KEY idx_stock_notify_buyer_status (buyer_id, status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '到货提醒订阅表';

-- ---------- 3. favorite 增加 group_id ----------
SET @ddl = (SELECT IF(COUNT(*) = 0,
        'ALTER TABLE favorite ADD COLUMN group_id BIGINT NULL COMMENT ''所属分组ID；NULL=未分组'' AFTER product_id',
        'DO 0')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'favorite' AND COLUMN_NAME = 'group_id');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 4. favorite 增加 snapshot_price ----------
SET @ddl = (SELECT IF(COUNT(*) = 0,
        'ALTER TABLE favorite ADD COLUMN snapshot_price DECIMAL(10,2) NULL COMMENT ''收藏时的价格快照'' AFTER group_id',
        'DO 0')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'favorite' AND COLUMN_NAME = 'snapshot_price');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 5. 分组筛选索引 ----------
SET @ddl = (SELECT IF(COUNT(*) = 0,
        'ALTER TABLE favorite ADD INDEX idx_favorite_buyer_group (buyer_id, group_id)',
        'DO 0')
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'favorite' AND INDEX_NAME = 'idx_favorite_buyer_group');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 6. 旧收藏回填快照价 ----------
-- 商品已删除的收藏保持 NULL：列表按「无快照」处理，不显示降价。
UPDATE favorite f
JOIN product p ON p.id = f.product_id
SET f.snapshot_price = p.price
WHERE f.snapshot_price IS NULL;
