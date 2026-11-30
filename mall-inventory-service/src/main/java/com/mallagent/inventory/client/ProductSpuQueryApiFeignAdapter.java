package com.mallagent.inventory.client;

import com.mallagent.common.error.CommonErrorCode;
import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.product.api.ProductSpuQueryApi;
import com.mallagent.module.product.api.ProductSpuQueryClient;
import com.mallagent.module.product.api.dto.SpuSnapshot;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 将 mall-product 远程 SPU 查询适配为本地商品契约。
 */
@Service
@RequiredArgsConstructor
public class ProductSpuQueryApiFeignAdapter implements ProductSpuQueryApi {

    private static final int MAX_BATCH = 200;

    private final ProductSpuQueryClient client;

    @Override
    public Optional<SpuSnapshot> findSpu(Long spuId) {
        if (spuId == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(client.findSpu(spuId));
        } catch (FeignException.NotFound ex) {
            return Optional.empty();
        } catch (FeignException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    public List<SpuSnapshot> findSpus(Collection<Long> spuIds) {
        if (spuIds == null || spuIds.isEmpty()) {
            return List.of();
        }
        if (spuIds.size() > MAX_BATCH) {
            throw new BusinessException(CommonErrorCode.BAD_REQUEST, "SPU 批量查询数量不能超过 200");
        }
        try {
            List<SpuSnapshot> spus = client.findSpus(spuIds);
            return spus == null ? List.of() : spus;
        } catch (FeignException ex) {
            throw unavailable(ex);
        }
    }

    private BusinessException unavailable(FeignException ex) {
        return new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE,
                "商品服务暂不可用", ex);
    }
}
