package com.mallagent.module.product.api;

import com.mallagent.module.product.api.dto.SpuSnapshot;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Collection;
import java.util.List;

/**
 * mall-product 内部 SPU 查询 Feign 客户端。
 */
@FeignClient(name = "mall-product", contextId = "productSpuQueryClient", path = "/internal/products")
public interface ProductSpuQueryClient {

    @GetMapping("/spus/{spuId}")
    SpuSnapshot findSpu(@PathVariable("spuId") Long spuId);

    @PostMapping("/spus/batch")
    List<SpuSnapshot> findSpus(@RequestBody Collection<Long> spuIds);
}
