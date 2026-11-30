-- Phase 5：库存业务操作状态与幂等锚点。
CREATE TABLE inventory_operation
(
    id              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    operation_id    CHAR(36)     NOT NULL COMMENT '业务操作 ID，稳定返回给调用方',
    operation_type  VARCHAR(16)  NOT NULL COMMENT 'ORDER/RESTORE',
    biz_no          VARCHAR(64)  NOT NULL COMMENT '订单号或售后单号',
    ref_biz_no      VARCHAR(64)  DEFAULT NULL COMMENT '回补时原订单号',
    request_hash    CHAR(64)     NOT NULL COMMENT '排序后 SKU/数量/refBizNo 的 SHA-256',
    status          VARCHAR(24)  NOT NULL COMMENT 'RESERVED/CONFIRMED/RELEASED/RESTORED',
    last_error      VARCHAR(512) DEFAULT NULL,
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_inventory_operation_id (operation_id),
    UNIQUE KEY uk_inventory_operation_biz (operation_type, biz_no),
    KEY idx_inventory_operation_status (status, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '库存业务操作状态';

CREATE TABLE inventory_inbox
(
    event_id     VARCHAR(64) NOT NULL COMMENT '消息事件 ID',
    event_type   VARCHAR(64) NOT NULL,
    biz_no       VARCHAR(64) NOT NULL,
    consumed_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (event_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '库存消费幂等';
