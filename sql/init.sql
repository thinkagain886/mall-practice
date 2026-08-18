CREATE DATABASE IF NOT EXISTS mall DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE mall;

CREATE TABLE IF NOT EXISTS `user` (
    id            BIGINT PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL UNIQUE,
    password      VARCHAR(128) NOT NULL,
    phone         VARCHAR(20)  NOT NULL,
    status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1正常 0禁用',
    version       INT          NOT NULL DEFAULT 0,
    is_deleted    TINYINT      NOT NULL DEFAULT 0,
    create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_phone (phone)
) COMMENT='用户';

CREATE TABLE IF NOT EXISTS goods (
    id            BIGINT PRIMARY KEY,
    name          VARCHAR(128) NOT NULL,
    price         DECIMAL(12,2) NOT NULL,
    stock         INT          NOT NULL DEFAULT 0,
    description   VARCHAR(512) DEFAULT NULL,
    status        TINYINT      NOT NULL DEFAULT 1,
    version       INT          NOT NULL DEFAULT 0,
    is_deleted    TINYINT      NOT NULL DEFAULT 0,
    create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_status (status)
) COMMENT='商品';

CREATE TABLE IF NOT EXISTS seckill_goods (
    id             BIGINT PRIMARY KEY,
    goods_id       BIGINT       NOT NULL,
    seckill_price  DECIMAL(12,2) NOT NULL,
    stock          INT          NOT NULL DEFAULT 0,
    start_time     DATETIME     NOT NULL,
    end_time       DATETIME     NOT NULL,
    version        INT          NOT NULL DEFAULT 0,
    is_deleted     TINYINT      NOT NULL DEFAULT 0,
    create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_goods (goods_id),
    INDEX idx_time (start_time, end_time)
) COMMENT='秒杀商品';

CREATE TABLE IF NOT EXISTS order_info (
    id            BIGINT PRIMARY KEY,
    order_no      VARCHAR(64)  NOT NULL UNIQUE,
    user_id       BIGINT       NOT NULL,
    goods_id      BIGINT       NOT NULL,
    amount        DECIMAL(12,2) NOT NULL,
    discount_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
    status        TINYINT      NOT NULL DEFAULT 0 COMMENT '0待支付 1已支付 2已取消 3已发货',
    version       INT          NOT NULL DEFAULT 0,
    is_deleted    TINYINT      NOT NULL DEFAULT 0,
    create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_user (user_id),
    INDEX idx_status_time (status, create_time)
) COMMENT='订单';

CREATE TABLE IF NOT EXISTS pay_order (
    id                 BIGINT PRIMARY KEY,
    pay_no             VARCHAR(64)  NOT NULL UNIQUE,
    order_no           VARCHAR(64)  NOT NULL,
    user_id            BIGINT       NOT NULL,
    amount             DECIMAL(12,2) NOT NULL,
    pay_status         TINYINT      NOT NULL DEFAULT 0 COMMENT '0待支付 1成功 2关闭 3退款',
    wx_transaction_id  VARCHAR(64)  DEFAULT NULL,
    notify_log         VARCHAR(1024) DEFAULT NULL,
    version            INT          NOT NULL DEFAULT 0,
    is_deleted         TINYINT      NOT NULL DEFAULT 0,
    create_time        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_order_no (order_no),
    INDEX idx_status_time (pay_status, create_time)
) COMMENT='支付单';

CREATE TABLE IF NOT EXISTS pay_refund (
    id             BIGINT PRIMARY KEY,
    refund_no      VARCHAR(64)  NOT NULL UNIQUE,
    pay_no         VARCHAR(64)  NOT NULL,
    order_no       VARCHAR(64)  NOT NULL,
    refund_amount  DECIMAL(12,2) NOT NULL,
    refund_status  TINYINT      NOT NULL DEFAULT 0 COMMENT '0处理中 1成功 2失败',
    version        INT          NOT NULL DEFAULT 0,
    is_deleted     TINYINT      NOT NULL DEFAULT 0,
    create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) COMMENT='退款单';

-- password = 123456 (BCrypt)
INSERT INTO `user` (id, username, password, phone, status)
VALUES (10001, 'demo', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', '13800000001', 1)
ON DUPLICATE KEY UPDATE username = username;

INSERT INTO goods (id, name, price, stock, description, status)
VALUES (1, '秒杀演示手机', 3999.00, 1000, '练习库存与缓存', 1)
ON DUPLICATE KEY UPDATE name = name;

INSERT INTO seckill_goods (id, goods_id, seckill_price, stock, start_time, end_time)
VALUES (1, 1, 99.00, 100, DATE_SUB(NOW(), INTERVAL 1 HOUR), DATE_ADD(NOW(), INTERVAL 7 DAY))
ON DUPLICATE KEY UPDATE stock = stock;
