package com.mallagent.module.order.api;

import com.mallagent.module.order.api.dto.OrderPaymentView;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
@FeignClient(name = "mall-trade", contextId = "orderPaymentClient", path = "/internal/orders")
public interface OrderPaymentClient {
    @PostMapping("/{orderNo}/payment-view")
    OrderPaymentView lockForPayment(@PathVariable("orderNo") String orderNo, @RequestParam("userId") Long userId);
    @PostMapping("/{orderNo}/paid")
    void markPaid(@PathVariable("orderNo") String orderNo, @RequestParam("userId") Long userId,
                  @RequestParam("paidAt") String paidAt);
}
