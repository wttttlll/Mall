package com.mallagent.integration;

import com.mallagent.support.TestProductCatalog;
import com.mallagent.support.TestUsers;

import java.util.List;
import java.util.UUID;

/**
 * mall-app 测试的商品夹具。
 *
 * <p>商品实现已迁到 mall-product-service；这里只生成契约快照，
 * 用于购物车、订单、库存、收藏等调用方的测试隔离。</p>
 */
abstract class AbstractProductIntegrationTest extends AbstractIntegrationTest {

    protected String uniqueSuffix() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    protected Long createCategory(String token, String name, Long parentId, Integer status) {
        return TestProductCatalog.nextId();
    }

    protected Long createBrand(String token, String name) {
        return TestProductCatalog.nextId();
    }

    protected Long createSpu(String token,
                             String name,
                             Long categoryId,
                             Long brandId,
                             String mainImage) {
        return TestProductCatalog.createSpu(name);
    }

    protected Long createSpec(String token, Long spuId, String name) {
        return TestProductCatalog.nextId();
    }

    protected Long createSpecValue(String token, Long spuId, Long specId, String value) {
        return TestProductCatalog.nextId();
    }

    protected Long createSku(String token,
                             Long spuId,
                             String skuCode,
                             String price,
                             List<Long> specValueIds) {
        return TestProductCatalog.createSku(spuId, skuCode, price);
    }

    protected void publish(String token, Long spuId) {
        TestProductCatalog.publish(spuId);
    }

    protected void offShelf(String token, Long spuId) {
        TestProductCatalog.offShelf(spuId);
    }

    protected void assignRole(String adminToken, String username, String roleCode) {
        TestUsers.assignRole(username, roleCode);
    }
}
