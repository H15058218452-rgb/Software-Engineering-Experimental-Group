-- =====================================================
-- 在线购物系统 数据库初始化脚本（幂等，可重复执行）
-- 迭代 2（挑战需求 A）版本：支持多商品、两级类别、库存、图集与富文本描述
--
-- 状态枚举：
--   商品 status: 0 在售 / 1 手动冻结 / 2 交易中冻结 / 3 已下架
--   意向 status: 0 排队中 / 1 交易中 / 2 交易成功 / 3 已作废
--               / 4 已撤销 / 5 重新排队中 / 6 最终失败
-- =====================================================

CREATE DATABASE IF NOT EXISTS shop DEFAULT CHARACTER SET utf8mb4;
USE shop;

CREATE TABLE IF NOT EXISTS seller (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    username      VARCHAR(50)  NOT NULL COMMENT '登录用户名（固定单账号）',
    password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt 加密密码',
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_seller_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '卖家表';

-- 买家账号表：用户名 + 密码登录，密码仅存 BCrypt 哈希；手机号选填
CREATE TABLE IF NOT EXISTS buyer (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    username      VARCHAR(20)  NOT NULL COMMENT '登录用户名，唯一',
    phone         VARCHAR(20)  NULL COMMENT '手机号，选填，用于关联意向单',
    password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt 加密密码',
    nickname      VARCHAR(50)  NULL COMMENT '昵称，可为空',
    address       VARCHAR(100) NULL COMMENT '默认交易地点，选填',
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_buyer_username (username),
    KEY idx_buyer_phone (phone)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '买家账号表';

-- 两级类别（parent_id 为 NULL 表示一级类别；只允许两级）
CREATE TABLE IF NOT EXISTS category (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    name       VARCHAR(50) NOT NULL COMMENT '类别名称',
    parent_id  BIGINT      NULL COMMENT '上级类别ID，NULL=一级类别',
    sort       INT         NOT NULL DEFAULT 0 COMMENT '排序值，越小越靠前',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_category_parent (parent_id, sort),
    UNIQUE KEY uk_category_parent_name (parent_id, name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '商品两级类别表';

-- 商品表：迭代 2 去掉「单活跃商品」唯一约束，改为一商品一队列；新增库存/类别/图库/富文本
CREATE TABLE IF NOT EXISTS product (
    id                BIGINT        NOT NULL AUTO_INCREMENT,
    name              VARCHAR(255)  NOT NULL COMMENT '商品名称',
    category_id       BIGINT        NULL COMMENT '二级类别ID',
    description       MEDIUMTEXT    NULL COMMENT '富文本描述（图文视频混排 HTML，已做白名单清洗）',
    image_url         VARCHAR(500)  NULL COMMENT '主图地址（等于图库第一张）',
    images_json       TEXT          NULL COMMENT '商品图库，JSON 字符串数组，最多 9 张',
    price             DECIMAL(10, 2) NOT NULL COMMENT '价格，>0，两位小数',
    stock             INT           NOT NULL DEFAULT 0 COMMENT '库存，>=0；成交扣减，归零自动下架',
    status            TINYINT       NOT NULL DEFAULT 0 COMMENT '0在售 1手动冻结 2交易中冻结 3已下架',
    current_intent_id BIGINT        NULL COMMENT '当前交易中的意向ID，非交易中为NULL',
    created_at        DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    off_shelf_at      DATETIME(3)   NULL COMMENT '下架时间（已下架时非空）',
    PRIMARY KEY (id),
    KEY idx_product_status (status, created_at),
    KEY idx_product_category (category_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '商品表';

CREATE TABLE IF NOT EXISTS intent (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    product_id BIGINT      NOT NULL COMMENT '所属商品ID',
    buyer_id   BIGINT      NULL COMMENT '下单买家ID，NULL=注册前口令码意向',
    code_hash  CHAR(64)    NOT NULL COMMENT '口令码 SHA-256 哈希（不存明文）',
    name       VARCHAR(50) NOT NULL COMMENT '买家姓名',
    phone      VARCHAR(20) NULL COMMENT '买家联系电话，选填；无手机号时为 NULL',
    status     TINYINT     NOT NULL DEFAULT 0 COMMENT '0排队中 1交易中 2交易成功 3已作废 4已撤销 5重新排队中 6最终失败',
    queued_at  DATETIME(3) NOT NULL COMMENT '排队时间，重新排队时更新为当前时间（排到队尾）',
    fail_count INT         NOT NULL DEFAULT 0 COMMENT '交易失败次数',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_intent_code (code_hash),
    KEY idx_intent_queue (product_id, status, queued_at),
    KEY idx_intent_product_phone (product_id, phone),
    KEY idx_intent_buyer (buyer_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '买家意向表（排队队列）';

-- 购物车表（需求 B2-1 / 迭代5）：同一买家 + 商品 + SKU 唯一，重复加入时累加数量
CREATE TABLE IF NOT EXISTS cart (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    buyer_id   BIGINT      NOT NULL COMMENT '所属买家ID',
    product_id BIGINT      NOT NULL COMMENT '商品ID',
    sku_no     VARCHAR(64) NULL COMMENT '所选SKU编码；旧数据可为NULL，见 migration-k',
    quantity   INT         NOT NULL DEFAULT 1 COMMENT '数量，>=1 且不超过库存',
    selected   TINYINT     NOT NULL DEFAULT 1 COMMENT '1勾选用于结算 0未勾选',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_cart_buyer_product_sku (buyer_id, product_id, sku_no),
    KEY idx_cart_buyer (buyer_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '购物车表';

-- 收藏表（需求 B2-2）：同一买家 + 商品唯一
CREATE TABLE IF NOT EXISTS favorite (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    buyer_id       BIGINT        NOT NULL COMMENT '所属买家ID',
    product_id     BIGINT        NOT NULL COMMENT '商品ID',
    group_id       BIGINT        NULL COMMENT '所属分组ID；NULL=未分组',
    snapshot_price DECIMAL(10,2) NULL COMMENT '收藏时的价格快照',
    created_at     DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_favorite_buyer_product (buyer_id, product_id),
    KEY idx_favorite_buyer (buyer_id, created_at),
    KEY idx_favorite_buyer_group (buyer_id, group_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '收藏表';

-- 收藏分组（迭代 6 · 个性化功能）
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

-- 到货提醒订阅（迭代 6 · 个性化功能）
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

-- 买家收货地址簿（挑战需求 C2-1）：字段与《接口契约-挑战需求C》一致
CREATE TABLE IF NOT EXISTS address (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    customer_id BIGINT       NOT NULL COMMENT '所属客户ID',
    receiver    VARCHAR(20)  NOT NULL COMMENT '收货人',
    phone       VARCHAR(11)  NOT NULL COMMENT '收货人手机号',
    region      VARCHAR(50)  NOT NULL COMMENT '所在地区',
    detail      VARCHAR(200) NOT NULL COMMENT '详细地址',
    is_default  TINYINT      NOT NULL DEFAULT 0 COMMENT '1默认地址',
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_address_customer (customer_id, is_default, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '买家收货地址簿';

-- 订单物流（挑战需求 C2-2）：一个订单只有一条物流记录
CREATE TABLE IF NOT EXISTS logistics (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    order_no     VARCHAR(32) NOT NULL COMMENT '订单号',
    logistics_no VARCHAR(32) NOT NULL COMMENT '物流单号',
    carrier      VARCHAR(32) NOT NULL COMMENT '快递公司',
    status       VARCHAR(16) NOT NULL DEFAULT 'SHIPPED' COMMENT 'SHIPPED/IN_TRANSIT/SIGNED',
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_logistics_order (order_no),
    KEY idx_logistics_no (logistics_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '订单物流信息';

-- 商品 SKU（迭代5 · ACP）：一个商品至少一条 SKU，无变体编码 P-{productId}
CREATE TABLE IF NOT EXISTS sku (
    id         BIGINT        NOT NULL AUTO_INCREMENT,
    product_id BIGINT        NOT NULL COMMENT '所属商品ID',
    sku_no     VARCHAR(64)   NOT NULL COMMENT 'SKU编码：P-{productId} 或 P-{productId}-{规格码}',
    spec_json  VARCHAR(1000) NULL COMMENT '规格JSON，无变体为 NULL',
    price      DECIMAL(10, 2) NOT NULL COMMENT '价格（元）',
    stock      INT           NOT NULL DEFAULT 0 COMMENT '库存，阶段3起为库存真源',
    status     TINYINT       NOT NULL DEFAULT 0 COMMENT '0在售 1冻结 3已下架',
    created_at DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_sku_no (sku_no),
    KEY idx_sku_product (product_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '商品 SKU 表';

-- ACP 购物车（迭代5 · ACP）：与 Web 旧 cart 表隔离，避免破坏 /api/buyer/cart
CREATE TABLE IF NOT EXISTS acp_cart (
    id          VARCHAR(40) NOT NULL COMMENT '购物车ID，cart_ 开头',
    status      VARCHAR(16) NOT NULL DEFAULT 'active' COMMENT 'active / canceled',
    currency    CHAR(3)     NOT NULL DEFAULT 'CNY',
    buyer_id    VARCHAR(64) NULL COMMENT '买家标识：Web 同步时为 buyerId，ACP 建车时为智能体传入值',
    buyer_name  VARCHAR(64) NULL COMMENT '买家名称',
    expires_at  DATETIME(3) NOT NULL COMMENT '过期时间：创建 + 7 天',
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_acp_cart_expires (expires_at),
    KEY idx_acp_cart_buyer (buyer_id, status, expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'ACP 购物车头表';

CREATE TABLE IF NOT EXISTS acp_cart_item (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    cart_id    VARCHAR(40) NOT NULL COMMENT '所属 ACP 购物车ID',
    sku_no     VARCHAR(64) NOT NULL COMMENT 'SKU编码',
    quantity   INT         NOT NULL COMMENT '数量，>=1',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_acp_cart_item (cart_id, sku_no),
    KEY idx_acp_cart_item_cart (cart_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'ACP 购物车行表';

-- ACP 写接口幂等键与响应快照（TTL 24 小时）
CREATE TABLE IF NOT EXISTS idempotency_keys (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    idem_key      VARCHAR(255) NOT NULL COMMENT 'Idempotency-Key 原值',
    scope         VARCHAR(120) NOT NULL COMMENT '端点标识，如 POST /carts',
    request_hash  CHAR(64)     NOT NULL COMMENT '请求体 SHA-256',
    status_code   INT          NULL COMMENT '首次响应状态码，NULL=处理中',
    response_body MEDIUMTEXT   NULL COMMENT '首次响应 JSON 快照',
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    expires_at    DATETIME(3)  NOT NULL COMMENT '过期时间：创建 + 24 小时',
    PRIMARY KEY (id),
    UNIQUE KEY uk_idem_scope_key (scope, idem_key),
    KEY idx_idem_expires (expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'ACP 幂等键与响应快照';
