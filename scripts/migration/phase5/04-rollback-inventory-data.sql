REPLACE INTO mallagent.stock_sku
    (id, sku_id, available_stock, locked_stock, version,
     created_at, updated_at, created_by, updated_by)
SELECT id, sku_id, available_stock, locked_stock, version,
       created_at, updated_at, created_by, updated_by
FROM mall_inventory.stock_sku;

REPLACE INTO mallagent.stock_flow
    (id, biz_type, biz_no, ref_biz_no, sku_id, quantity,
     change_available, change_locked, available_before, available_after,
     locked_before, locked_after, request_token, remark, created_at, created_by)
SELECT id, biz_type, biz_no, ref_biz_no, sku_id, quantity,
       change_available, change_locked, available_before, available_after,
       locked_before, locked_after, request_token, remark, created_at, created_by
FROM mall_inventory.stock_flow;
