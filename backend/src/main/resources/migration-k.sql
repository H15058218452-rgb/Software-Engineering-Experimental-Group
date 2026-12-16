-- =====================================================
-- 迭代 5（ACP 接入）数据库迁移：结算会话 + 订单 SKU 关联
--
-- 对应任务：
--   #22776 / #22777 [ACP] Checkout 五个端点与库存 CAS 扣减（杜美芳）
--   依赖：migration-g（order / order_item）、migration-j（sku / idempotency_keys）
--
-- 说明：
--   1. 会话行存明细/合计/提示快照，GET 直接返回权威状态，不受商品改价影响；
--   2. order 增 checkout_session_id、order_item 增 sku_no，形成「会话 → 订单 → SKU」链路；
--   3. 完全幂等，不使用 DELIMITER / 存储过程，每次启动可安全重跑。
-- =====================================================

USE shop;

-- ---------- 1. 结算会话表 ----------
CREATE TABLE IF NOT EXISTS checkout_session (
    id              VARCHAR(40)  NOT NULL COMMENT '会话ID，cs_yyyyMMdd_####',
    status          VARCHAR(16)  NOT NULL DEFAULT 'in_progress' COMMENT 'in_progress / completed / canceled',
    currency        CHAR(3)      NOT NULL DEFAULT 'CNY' COMMENT 'ISO 4217 货币',
    buyer_id        VARCHAR(64)  NULL COMMENT '智能体传入的买家标识，可空',
    buyer_name      VARCHAR(64)  NULL COMMENT '买家名称，可空',
    line_items_json MEDIUMTEXT   NOT NULL COMMENT '明细快照：[{id,name,quantity,unit_price,line_total}]，金额为分',
    totals_json     MEDIUMTEXT   NOT NULL COMMENT '合计快照：[{label,amount}]，金额为分',
    messages_json   MEDIUMTEXT   NOT NULL COMMENT '提示信息：[string]，无内容存 []',
    order_id        BIGINT       NULL COMMENT 'completed 后关联 order.id',
    expires_at      DATETIME(3)  NOT NULL COMMENT '会话有效期，创建时 +24h，过期读取返回 404',
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_checkout_status (status, created_at),
    KEY idx_checkout_expires (expires_at),
    UNIQUE KEY uk_checkout_order (order_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'ACP 结算会话表（三态：in_progress/completed/canceled）';

-- ---------- 1.1 补列：expires_at（对已建好旧表的库同样生效） ----------
SET @ddl = (SELECT IF(COUNT(*) = 0,
        'ALTER TABLE checkout_session ADD COLUMN expires_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT ''会话有效期'' AFTER order_id',
        'DO 0')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'checkout_session' AND COLUMN_NAME = 'expires_at');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 2. order.checkout_session_id ----------
SET @ddl = (SELECT IF(COUNT(*) = 0,
        'ALTER TABLE `order` ADD COLUMN checkout_session_id VARCHAR(40) NULL COMMENT ''ACP 结算会话ID'' AFTER status',
        'DO 0')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order' AND COLUMN_NAME = 'checkout_session_id');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 3. order_item.sku_no ----------
SET @ddl = (SELECT IF(COUNT(*) = 0,
        'ALTER TABLE order_item ADD COLUMN sku_no VARCHAR(64) NULL COMMENT ''下单时的 SKU 编码快照'' AFTER product_id',
        'DO 0')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_item' AND COLUMN_NAME = 'sku_no');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
