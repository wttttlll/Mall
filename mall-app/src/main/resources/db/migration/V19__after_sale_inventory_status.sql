ALTER TABLE after_sale_order
    ADD COLUMN inventory_status VARCHAR(24) NOT NULL DEFAULT 'NONE'
        COMMENT 'NONE/PENDING_RESTORE/RESTORED/FAILED' AFTER status,
    ADD COLUMN inventory_error VARCHAR(512) DEFAULT NULL AFTER inventory_status,
    ADD COLUMN inventory_retry_count INT NOT NULL DEFAULT 0 AFTER inventory_error,
    ADD COLUMN inventory_next_retry_at DATETIME(3) DEFAULT NULL AFTER inventory_retry_count;

CREATE INDEX idx_after_sale_inventory_status ON after_sale_order (inventory_status, updated_at);
