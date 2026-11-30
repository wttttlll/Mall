-- Phase 5：订单库存状态与交易 Outbox。
ALTER TABLE order_info
    ADD COLUMN inventory_status VARCHAR(24) NOT NULL DEFAULT 'RESERVED'
        COMMENT 'RESERVED/PENDING_CONFIRM/CONFIRMED/PENDING_RELEASE/RELEASED/PENDING_RESTORE/RESTORED/UNKNOWN'
        AFTER status;

CREATE INDEX idx_order_info_inventory_status ON order_info (inventory_status, updated_at);

CREATE TABLE outbox_event
(
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    event_id       CHAR(36)     NOT NULL,
    event_type     VARCHAR(64)  NOT NULL,
    business_type  VARCHAR(32)  NOT NULL,
    biz_no         VARCHAR(64)  NOT NULL,
    ref_biz_no     VARCHAR(64)  DEFAULT NULL,
    payload        JSON         NOT NULL,
    status         VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    retry_count    INT          NOT NULL DEFAULT 0,
    next_retry_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    lease_until    DATETIME(3)  DEFAULT NULL,
    last_error     VARCHAR(512) DEFAULT NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    published_at   DATETIME(3)  DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_outbox_event_id (event_id),
    KEY idx_outbox_due (status, next_retry_at, id),
    KEY idx_outbox_biz (business_type, biz_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '库存命令 Outbox';
