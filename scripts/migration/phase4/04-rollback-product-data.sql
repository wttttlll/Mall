-- Phase 4：从 mall_product 反向复制商品数据到 mallagent。
-- 仅在维护窗口、确认回滚时执行；会覆盖旧库对应商品数据。
REPLACE INTO mallagent.product_category
    (id, parent_id, name, level, sort, status, icon_url,
     created_at, updated_at, created_by, updated_by, deleted, version)
SELECT id, parent_id, name, level, sort, status, icon_url,
       created_at, updated_at, created_by, updated_by, deleted, version
FROM mall_product.product_category;

REPLACE INTO mallagent.product_brand
    (id, name, logo_url, description, status, sort,
     created_at, updated_at, created_by, updated_by, deleted, version)
SELECT id, name, logo_url, description, status, sort,
       created_at, updated_at, created_by, updated_by, deleted, version
FROM mall_product.product_brand;

REPLACE INTO mallagent.product_spu
    (id, category_id, brand_id, name, subtitle, main_image, description, status, sort,
     created_at, updated_at, created_by, updated_by, deleted, version)
SELECT id, category_id, brand_id, name, subtitle, main_image, description, status, sort,
       created_at, updated_at, created_by, updated_by, deleted, version
FROM mall_product.product_spu;

REPLACE INTO mallagent.product_spu_image
    (id, spu_id, image_url, sort, created_at)
SELECT id, spu_id, image_url, sort, created_at
FROM mall_product.product_spu_image;

REPLACE INTO mallagent.product_spec
    (id, spu_id, name, sort, created_at, updated_at, created_by, updated_by, deleted)
SELECT id, spu_id, name, sort, created_at, updated_at, created_by, updated_by, deleted
FROM mall_product.product_spec;

REPLACE INTO mallagent.product_spec_value
    (id, spec_id, spec_value, sort, created_at, updated_at, created_by, updated_by, deleted)
SELECT id, spec_id, spec_value, sort, created_at, updated_at, created_by, updated_by, deleted
FROM mall_product.product_spec_value;

REPLACE INTO mallagent.product_sku
    (id, spu_id, sku_code, price, market_price, image_url, status, spec_signature,
     created_at, updated_at, created_by, updated_by, deleted, version)
SELECT id, spu_id, sku_code, price, market_price, image_url, status, spec_signature,
       created_at, updated_at, created_by, updated_by, deleted, version
FROM mall_product.product_sku;

REPLACE INTO mallagent.product_sku_spec
    (id, sku_id, spec_id, spec_value_id, created_at)
SELECT id, sku_id, spec_id, spec_value_id, created_at
FROM mall_product.product_sku_spec;
