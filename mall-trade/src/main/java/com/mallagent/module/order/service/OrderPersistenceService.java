package com.mallagent.module.order.service;

import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.cart.api.CartCheckoutApi;
import com.mallagent.module.cart.api.dto.CartCheckoutItem;
import com.mallagent.module.order.entity.OrderInfo;
import com.mallagent.module.order.entity.OrderItem;
import com.mallagent.module.order.error.OrderErrorCode;
import com.mallagent.module.order.mapper.OrderInfoMapper;
import com.mallagent.module.order.mapper.OrderItemMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 订单本地落库事务。远程商品/地址/库存调用必须在此事务之前完成。
 */
@Service
@RequiredArgsConstructor
public class OrderPersistenceService {

    private final OrderInfoMapper orderInfoMapper;
    private final OrderItemMapper orderItemMapper;
    private final CartCheckoutApi cartCheckoutApi;
    private final com.mallagent.module.order.intent.OrderCreationIntentService orderCreationIntentService;

    @Transactional(propagation = Propagation.REQUIRED,
            isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void persist(Long userId,
                        OrderInfo order,
                        List<OrderItem> items,
                        List<CartCheckoutItem> expectedCartItems) {
        List<CartCheckoutItem> locked = cartCheckoutApi.lockSelectedItems(userId);
        assertCartUnchanged(expectedCartItems, locked);
        orderInfoMapper.insert(order);
        for (OrderItem item : items) {
            item.setOrderId(order.getId());
            orderItemMapper.insert(item);
        }
        cartCheckoutApi.clearSelectedItems(userId);
        orderCreationIntentService.complete(order.getOrderNo());
    }

    private void assertCartUnchanged(List<CartCheckoutItem> expected,
                                     List<CartCheckoutItem> locked) {
        if (locked.isEmpty()) {
            throw new BusinessException(OrderErrorCode.ORDER_CART_EMPTY);
        }
        Map<Long, Integer> expectedMap = expected.stream()
                .collect(Collectors.toMap(CartCheckoutItem::skuId, CartCheckoutItem::quantity,
                        (left, right) -> left));
        Map<Long, Integer> lockedMap = locked.stream()
                .collect(Collectors.toMap(CartCheckoutItem::skuId, CartCheckoutItem::quantity,
                        (left, right) -> left));
        if (!expectedMap.equals(lockedMap)) {
            throw new BusinessException(OrderErrorCode.ORDER_OPERATION_CONFLICT,
                    "购物车已变化，请刷新后重试");
        }
    }
}
