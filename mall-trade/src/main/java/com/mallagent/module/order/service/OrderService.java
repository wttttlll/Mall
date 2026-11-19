package com.mallagent.module.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mallagent.common.api.PageResult;
import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.cart.api.CartCheckoutApi;
import com.mallagent.module.cart.api.dto.CartCheckoutItem;
import com.mallagent.module.order.config.OrderProperties;
import com.mallagent.module.inventory.api.InventoryEventRecorder;
import com.mallagent.module.inventory.api.InventoryStockApi;
import com.mallagent.module.inventory.api.dto.StockCommand;
import com.mallagent.module.inventory.api.dto.StockItem;
import com.mallagent.module.order.dto.order.CreateOrderRequest;
import com.mallagent.module.order.dto.order.OrderItemResponse;
import com.mallagent.module.order.dto.order.OrderResponse;
import com.mallagent.module.order.dto.order.OrderSummaryResponse;
import com.mallagent.module.order.entity.OrderInfo;
import com.mallagent.module.order.entity.OrderItem;
import com.mallagent.module.order.enums.OrderStatus;
import com.mallagent.module.order.error.OrderErrorCode;
import com.mallagent.module.order.mapper.OrderInfoMapper;
import com.mallagent.module.order.mapper.OrderItemMapper;
import com.mallagent.module.product.api.ProductSkuQueryApi;
import com.mallagent.module.product.api.dto.SkuSnapshot;
import com.mallagent.module.user.api.UserAddressQueryApi;
import com.mallagent.module.user.api.dto.AddressSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 订单业务：从购物车下单、查询、取消。
 *
 * <p>下单事务内完成订单、明细、库存锁定和购物车清理；库存 API 使用 REQUIRED 传播加入本事务。</p>
 */
@Service
@RequiredArgsConstructor
public class OrderService {

    private static final Pattern IDEMPOTENCY_KEY_PATTERN = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_ORDER_NO_LENGTH = 64;
    private static final ZoneId ORDER_ZONE = ZoneId.of("Asia/Shanghai");

    private final OrderInfoMapper orderInfoMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderIdempotencyLookupService idempotencyLookupService;
    private final CartCheckoutApi cartCheckoutApi;
    private final ProductSkuQueryApi productSkuQueryApi;
    private final InventoryStockApi inventoryStockApi;
    private final InventoryEventRecorder inventoryEventRecorder;
    private final OrderPersistenceService orderPersistenceService;
    private final com.mallagent.module.order.intent.OrderCreationIntentService orderCreationIntentService;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    private final UserAddressQueryApi userAddressQueryApi;
    private final OrderProperties orderProperties;

    /**
     * 从购物车已勾选条目创建订单并锁定库存。
     */
    public OrderResponse create(Long userId, String idempotencyKey, CreateOrderRequest request) {
        String key = requireIdempotencyKey(idempotencyKey);
        OrderInfo existing = orderInfoMapper.selectByUserIdAndIdempotencyKey(userId, key);
        if (existing != null) {
            return toResponse(existing, orderItemMapper.selectByOrderId(existing.getId()));
        }

        Long addressId = requireAddressId(request);
        AddressSnapshot address = userAddressQueryApi.findForUser(userId, addressId)
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_ADDRESS_NOT_FOUND));
        List<CartCheckoutItem> cartItems = cartCheckoutApi.previewSelectedItems(userId);
        if (cartItems.isEmpty()) {
            OrderInfo concurrent = awaitExistingOrder(userId, key);
            if (concurrent != null) {
                return toResponse(concurrent, orderItemMapper.selectByOrderId(concurrent.getId()));
            }
            throw new BusinessException(OrderErrorCode.ORDER_CART_EMPTY);
        }

        List<OrderLine> lines = buildOrderLines(cartItems);
        BigDecimal totalAmount = lines.stream()
                .map(line -> line.item().getLineAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        String orderNo = deterministicOrderNo(userId, key);
        OrderInfo order = buildOrder(userId, orderNo, key, address);
        order.setTotalAmount(totalAmount);
        order.setItemCount(lines.size());
        List<OrderItem> items = lines.stream().map(OrderLine::item).toList();

        try {
            orderCreationIntentService.begin(userId, key, orderNo,
                    objectMapper.writeValueAsString(items));
        } catch (Exception ex) {
            throw new IllegalStateException("订单意图序列化失败", ex);
        }
        try {
            inventoryStockApi.lock(new StockCommand(orderNo, items.stream()
                    .map(item -> new StockItem(item.getSkuId(), item.getQuantity()))
                    .toList()));
        } catch (RuntimeException ex) {
            boolean unknownRemoteResult = ex instanceof BusinessException business
                    && business.getCode() == com.mallagent.common.error.CommonErrorCode
                    .SERVICE_UNAVAILABLE.code();
            if (!unknownRemoteResult) {
                orderCreationIntentService.abort(orderNo, ex.getMessage());
            }
            throw ex;
        }

        try {
            orderPersistenceService.persist(userId, order, items, cartItems);
        } catch (DuplicateKeyException ex) {
            for (int i = 0; i < 50; i++) {
                existing = idempotencyLookupService.findByIdempotencyKey(userId, key);
                if (existing != null) {
                    return toResponse(existing, orderItemMapper.selectByOrderId(existing.getId()));
                }
                try {
                    Thread.sleep(100L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            throw new BusinessException(OrderErrorCode.ORDER_OPERATION_CONFLICT,
                    OrderErrorCode.ORDER_OPERATION_CONFLICT.message(), ex);
        } catch (RuntimeException ex) {
            if (ex instanceof BusinessException business
                    && business.getCode() == OrderErrorCode.ORDER_CART_EMPTY.code()) {
                OrderInfo concurrent = awaitExistingOrder(userId, key);
                if (concurrent != null) {
                    return toResponse(concurrent,
                            orderItemMapper.selectByOrderId(concurrent.getId()));
                }
            }
            try {
                inventoryStockApi.release(new StockCommand(orderNo, items.stream()
                        .map(item -> new StockItem(item.getSkuId(), item.getQuantity()))
                        .toList()));
            } catch (RuntimeException releaseEx) {
                ex.addSuppressed(releaseEx);
            }
            orderCreationIntentService.abort(orderNo, ex.getMessage());
            throw ex;
        }
        return toResponse(order, items);
    }

    /**
     * 当前用户订单分页查询。
     */
    public PageResult<OrderSummaryResponse> list(Long userId,
                                                 long pageNum,
                                                 long pageSize,
                                                 String status) {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(Math.max(1, pageSize), MAX_PAGE_SIZE);
        OrderStatus parsedStatus = parseStatus(status);

        LambdaQueryWrapper<OrderInfo> wrapper = new LambdaQueryWrapper<OrderInfo>()
                .eq(OrderInfo::getUserId, userId)
                .orderByDesc(OrderInfo::getId);
        if (parsedStatus != null) {
            wrapper.eq(OrderInfo::getStatus, parsedStatus.name());
        }

        Page<OrderInfo> page = orderInfoMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<OrderSummaryResponse> list = page.getRecords().stream()
                .map(this::toSummary)
                .toList();
        return new PageResult<>(list, page.getTotal(), safePageNum, safePageSize);
    }

    /**
     * 当前用户订单详情。
     */
    public OrderResponse detail(Long userId, String orderNo) {
        OrderInfo order = requireOwnedOrder(userId, requireOrderNo(orderNo));
        return toResponse(order, orderItemMapper.selectByOrderId(order.getId()));
    }

    /**
     * 取消待支付订单并释放库存。已取消订单重复取消幂等成功。
     */
    @Transactional(propagation = Propagation.REQUIRED,
            isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public OrderResponse cancel(Long userId, String orderNo) {
        String safeOrderNo = requireOrderNo(orderNo);
        OrderInfo order = orderInfoMapper.selectByOrderNoForUpdate(safeOrderNo);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }

        if (OrderStatus.CANCELLED.name().equals(order.getStatus())) {
            return toResponse(order, orderItemMapper.selectByOrderId(order.getId()));
        }
        if (OrderStatus.PAID.name().equals(order.getStatus())) {
            throw new BusinessException(OrderErrorCode.ORDER_STATUS_CONFLICT, "已支付订单不能取消");
        }
        if (!OrderStatus.PENDING_PAYMENT.name().equals(order.getStatus())) {
            throw new BusinessException(OrderErrorCode.ORDER_STATUS_CONFLICT);
        }

        LocalDateTime now = LocalDateTime.now();
        List<OrderItem> items = releaseAndCancel(order, userId, now);
        return toResponse(order, items);
    }

    /**
     * 用户确认收货。仅已发货订单可确认；重复确认幂等返回当前订单。
     */
    @Transactional(propagation = Propagation.REQUIRED,
            isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public OrderResponse confirmReceipt(Long userId, String orderNo) {
        String safeOrderNo = requireOrderNo(orderNo);
        OrderInfo order = orderInfoMapper.selectByOrderNoForUpdate(safeOrderNo);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        if (OrderStatus.COMPLETED.name().equals(order.getStatus())) {
            return toResponse(order, orderItemMapper.selectByOrderId(order.getId()));
        }
        if (!OrderStatus.SHIPPED.name().equals(order.getStatus())) {
            throw new BusinessException(OrderErrorCode.ORDER_STATUS_CONFLICT, "仅已发货订单可以确认收货");
        }

        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        int updated = orderInfoMapper.markCompleted(safeOrderNo, userId, now);
        if (updated != 1) {
            throw new BusinessException(OrderErrorCode.ORDER_STATUS_CONFLICT);
        }
        order.setStatus(OrderStatus.COMPLETED.name());
        order.setCompletedAt(now);
        return toResponse(order, orderItemMapper.selectByOrderId(order.getId()));
    }

    /**
     * 超时扫描调用：在订单行锁内重新确认状态和创建时间，再释放库存并取消。
     * 返回 true 表示本次调用完成了取消；重复扫描或已被支付时返回 false。
     */
    @Transactional(propagation = Propagation.REQUIRED,
            isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public boolean cancelExpired(String orderNo, LocalDateTime now) {
        String safeOrderNo = requireOrderNo(orderNo);
        OrderInfo order = orderInfoMapper.selectByOrderNoForUpdate(safeOrderNo);
        if (order == null || !OrderStatus.PENDING_PAYMENT.name().equals(order.getStatus())) {
            return false;
        }
        if (!isExpired(order, now)) {
            return false;
        }
        releaseAndCancel(order, null, now);
        return true;
    }

    private List<OrderItem> releaseAndCancel(OrderInfo order, Long operatorId, LocalDateTime now) {
        List<OrderItem> items = orderItemMapper.selectByOrderId(order.getId());
        inventoryEventRecorder.recordRelease(order.getOrderNo(), items.stream()
                .map(item -> new StockItem(item.getSkuId(), item.getQuantity()))
                .toList());

        int updated = orderInfoMapper.markCancelled(order.getOrderNo(), operatorId, now);
        if (updated != 1) {
            throw new BusinessException(OrderErrorCode.ORDER_STATUS_CONFLICT);
        }
        order.setStatus(OrderStatus.CANCELLED.name());
        order.setCancelledAt(now);
        return items;
    }

    private boolean isExpired(OrderInfo order, LocalDateTime now) {
        return order.getCreatedAt() != null
                && !now.isBefore(order.getCreatedAt().plusMinutes(orderProperties.getTimeoutMinutes()));
    }

    private OffsetDateTime payDeadline(OrderInfo order) {
        return order.getCreatedAt() == null
                ? null
                : order.getCreatedAt()
                .plusMinutes(orderProperties.getTimeoutMinutes())
                .atZone(ORDER_ZONE)
                .toOffsetDateTime();
    }

    private List<OrderLine> buildOrderLines(List<CartCheckoutItem> cartItems) {
        List<CartCheckoutItem> sorted = cartItems.stream()
                .sorted(Comparator.comparing(CartCheckoutItem::skuId))
                .toList();
        List<Long> skuIds = sorted.stream().map(CartCheckoutItem::skuId).toList();
        Map<Long, SkuSnapshot> skuById = productSkuQueryApi.findSkus(skuIds).stream()
                .collect(Collectors.toMap(SkuSnapshot::skuId, Function.identity(), (left, right) -> left));

        List<OrderLine> lines = new ArrayList<>(sorted.size());
        for (CartCheckoutItem cartItem : sorted) {
            if (cartItem.skuId() == null || cartItem.skuId() <= 0) {
                throw new BusinessException(OrderErrorCode.ORDER_COMMAND_INVALID);
            }
            if (cartItem.quantity() == null || cartItem.quantity() <= 0) {
                throw new BusinessException(OrderErrorCode.ORDER_COMMAND_INVALID);
            }
            SkuSnapshot sku = skuById.get(cartItem.skuId());
            if (sku == null || !sku.purchasable()) {
                throw new BusinessException(OrderErrorCode.ORDER_PRODUCT_UNAVAILABLE);
            }
            if (sku.price() == null || sku.price().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException(OrderErrorCode.ORDER_PRODUCT_UNAVAILABLE);
            }

            BigDecimal unitPrice = sku.price().setScale(2, RoundingMode.HALF_UP);
            BigDecimal lineAmount = unitPrice.multiply(BigDecimal.valueOf(cartItem.quantity()))
                    .setScale(2, RoundingMode.HALF_UP);

            OrderItem item = new OrderItem();
            item.setSkuId(sku.skuId());
            item.setSpuId(sku.spuId());
            item.setSkuCode(sku.skuCode());
            item.setSpuName(sku.spuName());
            item.setImageUrl(sku.imageUrl());
            item.setSpecText(sku.specText());
            item.setUnitPrice(unitPrice);
            item.setQuantity(cartItem.quantity());
            item.setLineAmount(lineAmount);
            lines.add(new OrderLine(item));
        }
        return lines;
    }

    private OrderInfo awaitExistingOrder(Long userId, String key) {
        for (int i = 0; i < 50; i++) {
            OrderInfo existing = orderInfoMapper.selectByUserIdAndIdempotencyKey(userId, key);
            if (existing != null) {
                return existing;
            }
            try {
                Thread.sleep(100L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    private String deterministicOrderNo(Long userId, String idempotencyKey) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest((userId + "|" + idempotencyKey).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "ORD" + java.util.HexFormat.of().formatHex(hash).substring(0, 32).toUpperCase();
        } catch (Exception ex) {
            throw new IllegalStateException("orderNo generation failed", ex);
        }
    }

    private OrderInfo buildOrder(Long userId,
                                 String orderNo,
                                 String idempotencyKey,
                                 AddressSnapshot address) {
        OrderInfo order = new OrderInfo();
        order.setOrderNo(orderNo);
        order.setUserId(userId);
        order.setStatus(OrderStatus.PENDING_PAYMENT.name());
        order.setInventoryStatus("RESERVED");
        // 占位值；取到购物车和当前价格后在同一事务内回填。
        order.setTotalAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        order.setItemCount(1);
        order.setReceiverName(address.receiverName());
        order.setReceiverPhone(address.receiverPhone());
        order.setReceiverProvince(address.province());
        order.setReceiverCity(address.city());
        order.setReceiverDistrict(address.district());
        order.setReceiverDetailAddress(address.detailAddress());
        order.setReceiverPostalCode(address.postalCode());
        order.setIdempotencyKey(idempotencyKey);
        order.setVersion(0);
        return order;
    }

    private OrderInfo requireOwnedOrder(Long userId, String orderNo) {
        OrderInfo order = orderInfoMapper.selectByOrderNo(orderNo);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        return order;
    }

    private String requireOrderNo(String orderNo) {
        if (!StringUtils.hasText(orderNo) || orderNo.trim().length() > MAX_ORDER_NO_LENGTH) {
            throw new BusinessException(OrderErrorCode.ORDER_COMMAND_INVALID);
        }
        return orderNo.trim();
    }

    private String requireIdempotencyKey(String key) {
        if (!StringUtils.hasText(key) || !IDEMPOTENCY_KEY_PATTERN.matcher(key).matches()) {
            throw new BusinessException(OrderErrorCode.ORDER_IDEMPOTENCY_KEY_REQUIRED);
        }
        return key;
    }

    private Long requireAddressId(CreateOrderRequest request) {
        if (request == null || request.addressId() == null || request.addressId() <= 0) {
            throw new BusinessException(OrderErrorCode.ORDER_COMMAND_INVALID);
        }
        return request.addressId();
    }

    private OrderStatus parseStatus(String status) {
        if (!StringUtils.hasText(status)) {
            return null;
        }
        return OrderStatus.from(status)
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_COMMAND_INVALID));
    }

    private OrderResponse toResponse(OrderInfo order, List<OrderItem> items) {
        List<OrderItemResponse> itemResponses = items.stream()
                .map(item -> new OrderItemResponse(
                        item.getSkuId(),
                        item.getSpuId(),
                        item.getSkuCode(),
                        item.getSpuName(),
                        item.getImageUrl(),
                        item.getSpecText(),
                        item.getUnitPrice(),
                        item.getQuantity(),
                        item.getLineAmount()))
                .toList();
        return new OrderResponse(
                order.getOrderNo(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getItemCount(),
                order.getReceiverName(),
                order.getReceiverPhone(),
                order.getReceiverProvince(),
                order.getReceiverCity(),
                order.getReceiverDistrict(),
                order.getReceiverDetailAddress(),
                order.getReceiverPostalCode(),
                itemResponses,
                order.getCreatedAt(),
                payDeadline(order),
                order.getPaidAt(),
                order.getCancelledAt(),
                order.getShippingCompany(),
                order.getTrackingNo(),
                order.getShippedAt(),
                order.getCompletedAt()
        );
    }

    private OrderSummaryResponse toSummary(OrderInfo order) {
        return new OrderSummaryResponse(
                order.getOrderNo(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getItemCount(),
                order.getCreatedAt(),
                payDeadline(order),
                order.getPaidAt(),
                order.getCancelledAt()
        );
    }

    private record OrderLine(OrderItem item) {
    }
}
