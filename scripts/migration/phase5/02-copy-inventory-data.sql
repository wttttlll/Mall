-- Phase 5：复制库存主记录/流水，并为已有锁定订单重建库存操作状态。
REPLACE INTO mall_inventory.stock_sku
    (id, sku_id, available_stock, locked_stock, version,
     created_at, updated_at, created_by, updated_by)
SELECT id, sku_id, available_stock, locked_stock, version,
       created_at, updated_at, created_by, updated_by
FROM mallagent.stock_sku;

REPLACE INTO mall_inventory.stock_flow
    (id, biz_type, biz_no, ref_biz_no, sku_id, quantity,
     change_available, change_locked, available_before, available_after,
     locked_before, locked_after, request_token, remark, created_at, created_by)
SELECT id, biz_type, biz_no, ref_biz_no, sku_id, quantity,
       change_available, change_locked, available_before, available_after,
       locked_before, locked_after, request_token, remark, created_at, created_by
FROM mallagent.stock_flow;

-- 已有 ORDER_LOCK 的订单必须保留预留关系。
INSERT INTO mall_inventory.inventory_operation
    (operation_id, operation_type, biz_no, ref_biz_no, request_hash, status)
SELECT UUID(), 'ORDER', locks.biz_no, NULL,
       SHA2(CONCAT(locks.biz_no, '|', locks.items), 256),
       CASE
           WHEN EXISTS (SELECT 1 FROM mallagent.stock_flow d
                        WHERE d.biz_type = 'ORDER_DEDUCT' AND d.biz_no = locks.biz_no)
               THEN 'CONFIRMED'
           WHEN EXISTS (SELECT 1 FROM mallagent.stock_flow r
                        WHERE r.biz_type = 'ORDER_RELEASE' AND r.biz_no = locks.biz_no)
               THEN 'RELEASED'
           ELSE 'RESERVED'
       END
FROM (
    SELECT biz_no,
           GROUP_CONCAT(CONCAT(sku_id, ':', quantity) ORDER BY sku_id SEPARATOR ',') AS items
    FROM mallagent.stock_flow
    WHERE biz_type = 'ORDER_LOCK'
    GROUP BY biz_no
) locks
ON DUPLICATE KEY UPDATE status = VALUES(status);

-- 已有售后回补保留为 RESTORED 操作。
INSERT INTO mall_inventory.inventory_operation
    (operation_id, operation_type, biz_no, ref_biz_no, request_hash, status)
SELECT UUID(), 'RESTORE', r.biz_no, r.ref_biz_no,
       SHA2(CONCAT(r.biz_no, '|', COALESCE(r.ref_biz_no, ''), '|', r.items), 256),
       'RESTORED'
FROM (
    SELECT biz_no, ref_biz_no,
           GROUP_CONCAT(CONCAT(sku_id, ':', quantity) ORDER BY sku_id SEPARATOR ',') AS items
    FROM mallagent.stock_flow
    WHERE biz_type = 'RETURN_RESTORE'
    GROUP BY biz_no, ref_biz_no
) r
ON DUPLICATE KEY UPDATE status = VALUES(status);
