package com.mallagent.product.internal;

import com.mallagent.common.error.CommonErrorCode;
import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.product.api.ProductSkuQueryApi;
import com.mallagent.module.product.api.ProductSpuQueryApi;
import com.mallagent.module.product.api.dto.SkuSnapshot;
import com.mallagent.module.product.api.dto.SpuSnapshot;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 仅供受信任服务调用的商品内部只读接口。
 */
@RestController
@RequestMapping("/internal/products")
public class InternalProductController {

    private static final int MAX_BATCH = 200;

    private final ProductSkuQueryApi skuQueryApi;
    private final ProductSpuQueryApi spuQueryApi;

    public InternalProductController(ProductSkuQueryApi skuQueryApi,
                                     ProductSpuQueryApi spuQueryApi) {
        this.skuQueryApi = skuQueryApi;
        this.spuQueryApi = spuQueryApi;
    }

    @GetMapping("/skus/{skuId}")
    public ResponseEntity<SkuSnapshot> findSku(@PathVariable Long skuId) {
        Optional<SkuSnapshot> snapshot = skuQueryApi.findSku(skuId);
        return snapshot.map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/skus/batch")
    public List<SkuSnapshot> findSkus(@RequestBody Collection<Long> skuIds) {
        return skuQueryApi.findSkus(limitBatch(skuIds));
    }

    @GetMapping("/spus/{spuId}")
    public ResponseEntity<SpuSnapshot> findSpu(@PathVariable Long spuId) {
        Optional<SpuSnapshot> snapshot = spuQueryApi.findSpu(spuId);
        return snapshot.map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/spus/batch")
    public List<SpuSnapshot> findSpus(@RequestBody Collection<Long> spuIds) {
        return spuQueryApi.findSpus(limitBatch(spuIds));
    }

    private Collection<Long> limitBatch(Collection<Long> ids) {
        if (ids == null) {
            return List.of();
        }
        if (ids.size() > MAX_BATCH) {
            throw new BusinessException(CommonErrorCode.BAD_REQUEST,
                    "商品批量查询数量不能超过 " + MAX_BATCH);
        }
        return ids;
    }
}
