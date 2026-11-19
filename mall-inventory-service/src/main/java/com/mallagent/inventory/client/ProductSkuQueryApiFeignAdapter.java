package com.mallagent.inventory.client;

import com.mallagent.common.error.CommonErrorCode;
import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.product.api.ProductSkuQueryApi;
import com.mallagent.module.product.api.ProductSkuQueryClient;
import com.mallagent.module.product.api.dto.SkuSnapshot;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 将 mall-product 远程 SKU 查询适配为本地商品契约。
 */
@Service
@RequiredArgsConstructor
public class ProductSkuQueryApiFeignAdapter implements ProductSkuQueryApi {

    private static final int MAX_BATCH = 200;

    private final ProductSkuQueryClient client;

    @Override
    public Optional<SkuSnapshot> findSku(Long skuId) {
        if (skuId == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(client.findSku(skuId));
        } catch (FeignException.NotFound ex) {
            return Optional.empty();
        } catch (FeignException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    public List<SkuSnapshot> findSkus(Collection<Long> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return List.of();
        }
        if (skuIds.size() > MAX_BATCH) {
            throw new BusinessException(CommonErrorCode.BAD_REQUEST, "SKU 批量查询数量不能超过 200");
        }
        try {
            List<SkuSnapshot> skus = client.findSkus(skuIds);
            return skus == null ? List.of() : skus;
        } catch (FeignException ex) {
            throw unavailable(ex);
        }
    }

    private BusinessException unavailable(FeignException ex) {
        return new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE,
                "商品服务暂不可用", ex);
    }
}
