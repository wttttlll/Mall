package com.mallagent.support;

import com.mallagent.module.product.api.dto.SkuAvailability;
import com.mallagent.module.product.api.dto.SkuSnapshot;
import com.mallagent.module.product.api.dto.SpuSnapshot;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * mall-app 测试使用的合成商品目录。
 *
 * <p>购物车/订单/库存/收藏测试只依赖 ProductSkuQueryApi/ProductSpuQueryApi 契约；
 * 商品真实实现与商品数据库测试位于 mall-product-service。</p>
 */
public final class TestProductCatalog {

    private static final AtomicLong NEXT_ID = new AtomicLong(
            5_000_000L + (System.currentTimeMillis() % 1_000_000L) * 1000);
    private static final Map<Long, SkuSnapshot> SKUS = new LinkedHashMap<>();
    private static final Map<Long, SpuSnapshot> SPUS = new LinkedHashMap<>();

    private TestProductCatalog() {
    }

    public static Long nextId() {
        return NEXT_ID.incrementAndGet();
    }

    public static Long createSpu(String name) {
        Long spuId = nextId();
        SPUS.put(spuId, new SpuSnapshot(spuId, name, null, null, "DRAFT"));
        return spuId;
    }

    public static Long createSku(Long spuId, String skuCode, String price) {
        Long skuId = nextId();
        SpuSnapshot spu = SPUS.get(spuId);
        SKUS.put(skuId, new SkuSnapshot(
                skuId,
                spuId,
                skuCode,
                spu == null ? "测试商品" : spu.name(),
                "https://example.com/test-sku.png",
                new BigDecimal(price).setScale(2, RoundingMode.HALF_UP),
                null,
                SkuAvailability.SPU_NOT_ON_SHELF
        ));
        return skuId;
    }

    public static void publish(Long spuId) {
        SpuSnapshot spu = SPUS.get(spuId);
        if (spu != null) {
            SPUS.put(spuId, new SpuSnapshot(spu.id(), spu.name(), spu.subtitle(),
                    spu.mainImage(), "ON_SHELF"));
        }
        SKUS.replaceAll((skuId, sku) -> sku.spuId().equals(spuId)
                ? withAvailability(sku, SkuAvailability.AVAILABLE)
                : sku);
    }

    public static void offShelf(Long spuId) {
        SpuSnapshot spu = SPUS.get(spuId);
        if (spu != null) {
            SPUS.put(spuId, new SpuSnapshot(spu.id(), spu.name(), spu.subtitle(),
                    spu.mainImage(), "OFF_SHELF"));
        }
        SKUS.replaceAll((skuId, sku) -> sku.spuId().equals(spuId)
                ? withAvailability(sku, SkuAvailability.SPU_NOT_ON_SHELF)
                : sku);
    }

    public static void removeSku(Long skuId) {
        SKUS.remove(skuId);
    }

    public static void updatePrice(Long skuId, String price) {
        SkuSnapshot sku = SKUS.get(skuId);
        if (sku != null) {
            SKUS.put(skuId, new SkuSnapshot(sku.skuId(), sku.spuId(), sku.skuCode(),
                    sku.spuName(), sku.imageUrl(),
                    new BigDecimal(price).setScale(2, RoundingMode.HALF_UP),
                    sku.specText(), sku.availability()));
        }
    }

    public static Optional<SkuSnapshot> findSku(Long skuId) {
        return Optional.ofNullable(SKUS.get(skuId));
    }

    public static List<SkuSnapshot> findSkus(Collection<Long> skuIds) {
        if (skuIds == null) {
            return List.of();
        }
        return skuIds.stream()
                .map(SKUS::get)
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    public static Optional<SpuSnapshot> findSpu(Long spuId) {
        return Optional.ofNullable(SPUS.get(spuId));
    }

    public static List<SpuSnapshot> findSpus(Collection<Long> spuIds) {
        if (spuIds == null) {
            return List.of();
        }
        return spuIds.stream()
                .map(SPUS::get)
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    private static SkuSnapshot withAvailability(SkuSnapshot sku, SkuAvailability availability) {
        return new SkuSnapshot(sku.skuId(), sku.spuId(), sku.skuCode(), sku.spuName(),
                sku.imageUrl(), sku.price(), sku.specText(), availability);
    }
}
