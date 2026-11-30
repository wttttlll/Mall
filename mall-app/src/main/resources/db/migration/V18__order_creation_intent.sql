CREATE TABLE order_creation_intent
(
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    order_no        VARCHAR(64) NOT NULL,
    user_id         BIGINT      NOT NULL,
    idempotency_key VARCHAR(64) NOT NULL,
    status          VARCHAR(16) NOT NULL COMMENT 'RESERVING/COMPLETED/ABORTED',
    payload         JSON        NOT NULL COMMENT '订单明细快照，用于恢复/释放',
    last_error      VARCHAR(512) DEFAULT NULL,
    created_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_intent_order_no (order_no),
    UNIQUE KEY uk_intent_user_key (user_id, idempotency_key),
    KEY idx_intent_status (status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
