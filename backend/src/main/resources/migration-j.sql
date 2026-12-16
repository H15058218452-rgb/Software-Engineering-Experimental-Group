-- =====================================================
-- 迭代 5（ACP 接入）数据库迁移：SKU + Agent 购物车 + 幂等
--
-- 对应任务：
--   #22778 / #22779 [ACP] Cart 四个端点与 Web 购物车映射（李炫苇）
--   依赖：杜美芳《接入协议约定-ACP》§3 幂等、§4.2 SKU、§4.3 TTL
--
-- 说明：
--   1. 现有 cart 表（迭代3 Web 购物车 buyer_id + product_id）保持不动，
--      ACP 使用独立表 acp_cart / acp_cart_item，避免破坏 /api/buyer/cart；
--   2. SKU 编码规则：无变体 P-{productId}，有变体 P-{productId}-{规格码}；
--   3. 存量商品各生成一条默认 SKU（价格/库存从 product 复制，可重复执行）；
--   4. 完全幂等，不使用 DELIMITER / 存储过程，每次启动可安全重跑。
-- =====================================================

USE shop;

-- ---------- 1. SKU 表：一个商品至少一条 SKU ----------
CREATE TABLE IF NOT EXISTS sku (
    id         BIGINT        NOT NULL AUTO_INCREMENT,
    product_id BIGINT        NOT NULL COMMENT '所属商品ID',
    sku_no     VARCHAR(64)   NOT NULL COMMENT 'SKU编码：P-{productId} 或 P-{productId}-{规格码}',
    spec_json  VARCHAR(1000) NULL COMMENT '规格JSON，如 {"颜色":"黑"}；无变体为 NULL',
    price      DECIMAL(10, 2) NOT NULL COMMENT '价格（元），出 ACP 时转整数分',
    stock      INT           NOT NULL DEFAULT 0 COMMENT '库存，阶段3起为库存真源',
    status     TINYINT       NOT NULL DEFAULT 0 COMMENT '0在售 1冻结 3已下架（与 product.status 对齐）',
    created_at DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_sku_no (sku_no),
    KEY idx_sku_product (product_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '商品 SKU 表';

-- 存量商品补默认 SKU：已有 SKU 的商品跳过，保证可重复执行
INSERT INTO sku (product_id, sku_no, spec_json, price, stock, status)
SELECT p.id,
       CONCAT('P-', p.id),
       NULL,
       p.price,
       p.stock,
       CASE p.status WHEN 0 THEN 0 WHEN 3 THEN 3 ELSE 1 END
FROM product p
WHERE NOT EXISTS (
    SELECT 1 FROM sku s WHERE s.product_id = p.id
);

-- ---------- 2. ACP 购物车头表 ----------
CREATE TABLE IF NOT EXISTS acp_cart (
    id          VARCHAR(40) NOT NULL COMMENT '购物车ID，cart_ 开头',
    status      VARCHAR(16) NOT NULL DEFAULT 'active' COMMENT 'active / canceled',
    currency    CHAR(3)     NOT NULL DEFAULT 'CNY' COMMENT 'ISO 4217 货币',
    buyer_id    VARCHAR(64) NULL COMMENT '买家标识：Web 同步时为 buyerId，ACP 建车时为智能体传入值',
    buyer_name  VARCHAR(64) NULL COMMENT '买家名称，可空',
    expires_at  DATETIME(3) NOT NULL COMMENT '过期时间：创建时间 + 7 天',
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_acp_cart_expires (expires_at),
    KEY idx_acp_cart_buyer (buyer_id, status, expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'ACP 购物车头表（TTL 7 天）';

-- 已存在的 acp_cart 表补买家索引（A2-5：Web 加购后按 buyer_id 找车）
SET @ddl = (SELECT IF(COUNT(*) = 0,
        'ALTER TABLE acp_cart ADD INDEX idx_acp_cart_buyer (buyer_id, status, expires_at)',
        'DO 0')
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'acp_cart' AND INDEX_NAME = 'idx_acp_cart_buyer');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 3. ACP 购物车行表：同一购物车同一 SKU 仅一条 ----------
CREATE TABLE IF NOT EXISTS acp_cart_item (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    cart_id    VARCHAR(40) NOT NULL COMMENT '所属 ACP 购物车ID',
    sku_no     VARCHAR(64) NOT NULL COMMENT 'SKU编码，对应 sku.sku_no',
    quantity   INT         NOT NULL COMMENT '数量，>=1',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_acp_cart_item (cart_id, sku_no),
    KEY idx_acp_cart_item_cart (cart_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'ACP 购物车行表';

-- ---------- 4. 幂等键表：写接口响应快照，TTL 24 小时 ----------
-- 协议里的列名 key 是 MySQL 保留字，落库列名用 idem_key；
-- 唯一性按 (scope, idem_key)，同一 key 可用于不同端点。
CREATE TABLE IF NOT EXISTS idempotency_keys (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    idem_key      VARCHAR(255) NOT NULL COMMENT '请求头 Idempotency-Key 原值',
    scope         VARCHAR(120) NOT NULL COMMENT '端点标识，如 POST /carts',
    request_hash  CHAR(64)     NOT NULL COMMENT '请求体 SHA-256，同 key 异 body 冲突',
    status_code   INT          NULL COMMENT '首次响应 HTTP 状态码，NULL 表示处理中',
    response_body MEDIUMTEXT   NULL COMMENT '首次响应 JSON 快照',
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    expires_at    DATETIME(3)  NOT NULL COMMENT '过期时间：创建时间 + 24 小时',
    PRIMARY KEY (id),
    UNIQUE KEY uk_idem_scope_key (scope, idem_key),
    KEY idx_idem_expires (expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'ACP 写接口幂等键与响应快照';
