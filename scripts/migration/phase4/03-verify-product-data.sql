-- Phase 4：商品数据复制一致性校验。
SELECT 'product_category' AS table_name,
       (SELECT COUNT(*) FROM mallagent.product_category) AS source_count,
       (SELECT COUNT(*) FROM mall_product.product_category) AS target_count,
       (SELECT COUNT(*) FROM mallagent.product_category) - (SELECT COUNT(*) FROM mall_product.product_category) AS diff_count
UNION ALL
SELECT 'product_brand',
       (SELECT COUNT(*) FROM mallagent.product_brand),
       (SELECT COUNT(*) FROM mall_product.product_brand),
       (SELECT COUNT(*) FROM mallagent.product_brand) - (SELECT COUNT(*) FROM mall_product.product_brand)
UNION ALL
SELECT 'product_spu',
       (SELECT COUNT(*) FROM mallagent.product_spu),
       (SELECT COUNT(*) FROM mall_product.product_spu),
       (SELECT COUNT(*) FROM mallagent.product_spu) - (SELECT COUNT(*) FROM mall_product.product_spu)
UNION ALL
SELECT 'product_spu_image',
       (SELECT COUNT(*) FROM mallagent.product_spu_image),
       (SELECT COUNT(*) FROM mall_product.product_spu_image),
       (SELECT COUNT(*) FROM mallagent.product_spu_image) - (SELECT COUNT(*) FROM mall_product.product_spu_image)
UNION ALL
SELECT 'product_spec',
       (SELECT COUNT(*) FROM mallagent.product_spec),
       (SELECT COUNT(*) FROM mall_product.product_spec),
       (SELECT COUNT(*) FROM mallagent.product_spec) - (SELECT COUNT(*) FROM mall_product.product_spec)
UNION ALL
SELECT 'product_spec_value',
       (SELECT COUNT(*) FROM mallagent.product_spec_value),
       (SELECT COUNT(*) FROM mall_product.product_spec_value),
       (SELECT COUNT(*) FROM mallagent.product_spec_value) - (SELECT COUNT(*) FROM mall_product.product_spec_value)
UNION ALL
SELECT 'product_sku',
       (SELECT COUNT(*) FROM mallagent.product_sku),
       (SELECT COUNT(*) FROM mall_product.product_sku),
       (SELECT COUNT(*) FROM mallagent.product_sku) - (SELECT COUNT(*) FROM mall_product.product_sku)
UNION ALL
SELECT 'product_sku_spec',
       (SELECT COUNT(*) FROM mallagent.product_sku_spec),
       (SELECT COUNT(*) FROM mall_product.product_sku_spec),
       (SELECT COUNT(*) FROM mallagent.product_sku_spec) - (SELECT COUNT(*) FROM mall_product.product_sku_spec);

SELECT 'spu_id_missing_in_target' AS check_name, COUNT(*) AS mismatch_count
FROM mallagent.product_spu s
LEFT JOIN mall_product.product_spu t ON t.id = s.id
WHERE t.id IS NULL;

SELECT 'sku_id_missing_in_target' AS check_name, COUNT(*) AS mismatch_count
FROM mallagent.product_sku s
LEFT JOIN mall_product.product_sku t ON t.id = s.id
WHERE t.id IS NULL;

SELECT 'sku_orphan_in_target' AS check_name, COUNT(*) AS mismatch_count
FROM mall_product.product_sku s
LEFT JOIN mall_product.product_spu p ON p.id = s.spu_id
WHERE p.id IS NULL;

SELECT 'sku_spec_orphan_in_target' AS check_name, COUNT(*) AS mismatch_count
FROM mall_product.product_sku_spec ss
LEFT JOIN mall_product.product_sku s ON s.id = ss.sku_id
LEFT JOIN mall_product.product_spec p ON p.id = ss.spec_id
LEFT JOIN mall_product.product_spec_value v ON v.id = ss.spec_value_id
WHERE s.id IS NULL OR p.id IS NULL OR v.id IS NULL;

SELECT 'price_precision_mismatch' AS check_name, COUNT(*) AS mismatch_count
FROM mallagent.product_sku s
JOIN mall_product.product_sku t ON t.id = s.id
WHERE s.price <> t.price OR (s.market_price IS NULL) <> (t.market_price IS NULL)
   OR (s.market_price IS NOT NULL AND s.market_price <> t.market_price);
