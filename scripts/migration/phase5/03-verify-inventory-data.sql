SELECT 'stock_sku' AS table_name,
       (SELECT COUNT(*) FROM mallagent.stock_sku) AS source_count,
       (SELECT COUNT(*) FROM mall_inventory.stock_sku) AS target_count,
       (SELECT COUNT(*) FROM mallagent.stock_sku) - (SELECT COUNT(*) FROM mall_inventory.stock_sku) AS diff_count
UNION ALL
SELECT 'stock_flow',
       (SELECT COUNT(*) FROM mallagent.stock_flow),
       (SELECT COUNT(*) FROM mall_inventory.stock_flow),
       (SELECT COUNT(*) FROM mallagent.stock_flow) - (SELECT COUNT(*) FROM mall_inventory.stock_flow);

SELECT 'available_sum_diff' AS check_name,
       (SELECT COALESCE(SUM(available_stock),0) FROM mallagent.stock_sku)
       - (SELECT COALESCE(SUM(available_stock),0) FROM mall_inventory.stock_sku) AS mismatch
UNION ALL
SELECT 'locked_sum_diff',
       (SELECT COALESCE(SUM(locked_stock),0) FROM mallagent.stock_sku)
       - (SELECT COALESCE(SUM(locked_stock),0) FROM mall_inventory.stock_sku);

SELECT 'lock_orders_missing_operation' AS check_name, COUNT(*) AS mismatch_count
FROM (SELECT DISTINCT biz_no FROM mallagent.stock_flow WHERE biz_type = 'ORDER_LOCK') l
LEFT JOIN mall_inventory.inventory_operation o
       ON o.operation_type = 'ORDER' AND o.biz_no = l.biz_no
WHERE o.id IS NULL;

SELECT 'operation_status_mismatch' AS check_name, COUNT(*) AS mismatch_count
FROM mall_inventory.inventory_operation o
WHERE o.operation_type = 'ORDER'
  AND o.status = 'RESERVED'
  AND EXISTS (SELECT 1 FROM mall_inventory.stock_flow f
              WHERE f.biz_no = o.biz_no
                AND f.biz_type IN ('ORDER_DEDUCT','ORDER_RELEASE'));

SELECT 'flow_orphan' AS check_name, COUNT(*) AS mismatch_count
FROM mall_inventory.stock_flow f
LEFT JOIN mall_inventory.stock_sku s ON s.sku_id = f.sku_id
WHERE s.id IS NULL;
