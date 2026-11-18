package com.mallagent.module.product.api;

import com.mallagent.module.product.api.dto.SkuSnapshot;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Collection;
import java.util.List;

/**
 * mall-product 内部 SKU 查询 Feign 客户端。
 */
@FeignClient(name = "mall-product", contextId = "productSkuQueryClient", path = "/internal/products")
public interface ProductSkuQueryClient {

    @GetMapping("/skus/{skuId}")
    SkuSnapshot findSku(@PathVariable("skuId") Long skuId);

    @PostMapping("/skus/batch")
    List<SkuSnapshot> findSkus(@RequestBody Collection<Long> skuIds);
}
