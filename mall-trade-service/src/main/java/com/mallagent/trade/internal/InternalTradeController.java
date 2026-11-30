package com.mallagent.trade.internal;
import com.mallagent.module.order.api.OrderAfterSaleQueryApi;
import com.mallagent.module.order.api.OrderReviewQueryApi;
import com.mallagent.module.order.api.OrderPaymentApi;
import com.mallagent.module.order.api.dto.AfterSaleOrderView;
import com.mallagent.module.order.api.dto.OrderPaymentView;
import com.mallagent.module.order.api.dto.ReviewableOrderItem;
import com.mallagent.module.order.mapper.OrderInfoMapper;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
@RestController @RequestMapping("/internal/orders")
public class InternalTradeController {
    private final OrderPaymentApi paymentApi;
    private final OrderAfterSaleQueryApi afterSaleQueryApi;
    private final OrderReviewQueryApi orderReviewQueryApi;
    private final OrderInfoMapper orderInfoMapper;
    public InternalTradeController(OrderPaymentApi paymentApi, OrderAfterSaleQueryApi afterSaleQueryApi, OrderReviewQueryApi orderReviewQueryApi, OrderInfoMapper orderInfoMapper) {
        this.paymentApi = paymentApi; this.afterSaleQueryApi = afterSaleQueryApi; this.orderReviewQueryApi = orderReviewQueryApi; this.orderInfoMapper = orderInfoMapper;
    }
    @Transactional
    @PostMapping("/{orderNo}/payment-view")
    public OrderPaymentView paymentView(@PathVariable String orderNo, @RequestParam Long userId) { return paymentApi.lockForPayment(orderNo, userId); }
    @Transactional
    @PostMapping("/{orderNo}/paid")
    public void paid(@PathVariable String orderNo, @RequestParam Long userId, @RequestParam String paidAt) { paymentApi.markPaid(orderNo, userId, LocalDateTime.parse(paidAt)); }
    @GetMapping("/{orderNo}/after-sale-view")
    public ResponseEntity<AfterSaleOrderView> afterSaleView(@PathVariable String orderNo) { return afterSaleQueryApi.findOrder(orderNo).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build()); }
    @GetMapping("/{orderNo}/review-item")
    public ResponseEntity<ReviewableOrderItem> reviewItem(@PathVariable String orderNo, @RequestParam Long userId, @RequestParam Long skuId) { return orderReviewQueryApi.findCompletedOrderItem(userId, orderNo, skuId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build()); }
    @PostMapping("/{orderNo}/inventory-status")
    public void inventoryStatus(@PathVariable String orderNo, @RequestParam String status) { orderInfoMapper.updateInventoryStatus(orderNo, status); }
}
