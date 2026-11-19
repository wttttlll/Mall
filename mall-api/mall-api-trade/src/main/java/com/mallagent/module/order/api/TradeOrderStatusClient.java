package com.mallagent.module.order.api;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "mall-trade", contextId = "tradeOrderStatusClient", path = "/internal/orders")
public interface TradeOrderStatusClient {
    @PostMapping("/{orderNo}/inventory-status")
    void updateInventoryStatus(@PathVariable("orderNo") String orderNo,
                               @RequestParam("status") String status);
}
