package com.mallagent.module.order.api;
import com.mallagent.module.order.api.dto.AfterSaleOrderView;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import java.util.Optional;
@FeignClient(name = "mall-trade", contextId = "orderAfterSaleQueryClient", path = "/internal/orders")
public interface OrderAfterSaleQueryClient {
    @GetMapping("/{orderNo}/after-sale-view")
    AfterSaleOrderView findOrder(@PathVariable("orderNo") String orderNo);
}
