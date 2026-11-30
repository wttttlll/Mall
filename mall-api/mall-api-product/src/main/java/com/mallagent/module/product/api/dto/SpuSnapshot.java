package com.mallagent.module.product.api.dto;

/**
 * 跨模块使用的商品 SPU 简要快照，不包含商品模块内部结构。
 */
public record SpuSnapshot(
        Long id,
        String name,
        String subtitle,
        String mainImage,
        String status
) {

    /**
     * 是否处于上架状态。
     *
     * <p>用于其他模块判断商品可用性，避免直接依赖商品模块内部枚举。</p>
     */
    public boolean onShelf() {
        return "ON_SHELF".equals(status);
    }
}
