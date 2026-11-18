-- Phase 4：将旧库 mallagent 的商品数据复制到 mall_product。
-- 保留原主键；不复制生成列（active_*），由 MySQL 重新生成。
-- 执行前停止商品写操作并备份。

REPLACE INTO mall_product.product_category
    (id, parent_id, name, level, sort, status, icon_url,
     created_at, updated_at, created_by, updated_by, deleted, version)
SELECT id, parent_id, name, level, sort, status, icon_url,
       created_at, updated_at, created_by, updated_by, deleted, version
FROM mallagent.product_category;

REPLACE INTO mall_product.product_brand
    (id, name, logo_url, description, status, sort,
     created_at, updated_at, created_by, updated_by, deleted, version)
SELECT id, name, logo_url, description, status, sort,
       created_at, updated_at, created_by, updated_by, deleted, version
FROM mallagent.product_brand;

REPLACE INTO mall_product.product_spu
    (id, category_id, brand_id, name, subtitle, main_image, description, status, sort,
     created_at, updated_at, created_by, updated_by, deleted, version)
SELECT id, category_id, brand_id, name, subtitle, main_image, description, status, sort,
       created_at, updated_at, created_by, updated_by, deleted, version
FROM mallagent.product_spu;

REPLACE INTO mall_product.product_spu_image
    (id, spu_id, image_url, sort, created_at)
SELECT id, spu_id, image_url, sort, created_at
FROM mallagent.product_spu_image;

REPLACE INTO mall_product.product_spec
    (id, spu_id, name, sort, created_at, updated_at, created_by, updated_by, deleted)
SELECT id, spu_id, name, sort, created_at, updated_at, created_by, updated_by, deleted
FROM mallagent.product_spec;

REPLACE INTO mall_product.product_spec_value
    (id, spec_id, spec_value, sort, created_at, updated_at, created_by, updated_by, deleted)
SELECT id, spec_id, spec_value, sort, created_at, updated_at, created_by, updated_by, deleted
FROM mallagent.product_spec_value;

REPLACE INTO mall_product.product_sku
    (id, spu_id, sku_code, price, market_price, image_url, status, spec_signature,
     created_at, updated_at, created_by, updated_by, deleted, version)
SELECT id, spu_id, sku_code, price, market_price, image_url, status, spec_signature,
       created_at, updated_at, created_by, updated_by, deleted, version
FROM mallagent.product_sku;

REPLACE INTO mall_product.product_sku_spec
    (id, sku_id, spec_id, spec_value_id, created_at)
SELECT id, sku_id, spec_id, spec_value_id, created_at
FROM mallagent.product_sku_spec;
