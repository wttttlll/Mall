-- 阶段 8（MVP 简化版）：订单发货、确认收货与订单管理权限。
-- 物流仅保存快递公司和运单号，不接真实物流公司；发货和确认收货不再修改库存。

ALTER TABLE order_info
    ADD COLUMN shipping_company VARCHAR(64) DEFAULT NULL COMMENT '快递公司' AFTER cancelled_at,
    ADD COLUMN tracking_no      VARCHAR(64) DEFAULT NULL COMMENT '物流单号' AFTER shipping_company,
    ADD COLUMN shipped_at       DATETIME(3) DEFAULT NULL COMMENT '发货时间' AFTER tracking_no,
    ADD COLUMN completed_at     DATETIME(3) DEFAULT NULL COMMENT '完成时间' AFTER shipped_at,
    DROP CHECK chk_order_info_status,
    ADD CONSTRAINT chk_order_info_status
        CHECK (status IN ('PENDING_PAYMENT', 'PAID', 'SHIPPED', 'COMPLETED', 'CANCELLED')),
    ADD KEY idx_order_info_status_id (status, id);

