package com.mallagent.module.order.api;
import com.mallagent.module.order.api.dto.ReviewableOrderItem;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
@FeignClient(name = "mall-trade", contextId = "orderReviewQueryClient", path = "/internal/orders")
public interface OrderReviewQueryClient {
    @GetMapping("/{orderNo}/review-item")
    ReviewableOrderItem reviewItem(@PathVariable("orderNo") String orderNo,
                                   @RequestParam("userId") Long userId,
                                   @RequestParam("skuId") Long skuId);
}
