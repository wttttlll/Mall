-- 权限版本 Redis 同步失败补偿表。
CREATE TABLE auth_version_sync
(
    user_id        BIGINT      NOT NULL COMMENT '用户 ID',
    target_version INT         NOT NULL COMMENT '需要同步到 Redis 的版本',
    status         VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING',
    retry_count    INT         NOT NULL DEFAULT 0 COMMENT '补偿次数',
    next_retry_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '下次补偿时间',
    last_error     VARCHAR(512)         DEFAULT NULL COMMENT '最近错误',
    created_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
    updated_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
    PRIMARY KEY (user_id),
    KEY idx_auth_version_sync_due (status, next_retry_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT = '权限版本同步补偿';
