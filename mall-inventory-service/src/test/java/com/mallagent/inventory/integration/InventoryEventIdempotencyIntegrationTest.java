package com.mallagent.inventory.integration;

import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.inventory.api.dto.StockItem;
import com.mallagent.module.inventory.error.InventoryErrorCode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryEventIdempotencyIntegrationTest extends AbstractInventoryServiceIntegrationTest {

    @Test
    void duplicateMessageAndDuplicateOperationAreIdempotent() {
        Long skuId = seedStock(10);
        String orderNo = "EVENT_" + System.nanoTime();
        commandService.reserve(command(orderNo, skuId, 2));
        String eventId = UUID.randomUUID().toString();
        List<StockItem> items = List.of(new StockItem(skuId, 2));
        commandService.handleEvent(eventId, "INVENTORY_CONFIRM", orderNo, null, items);
        assertAvailable(skuId, 8, 0);
        // 同一消息重投：Inbox 拦截。
        commandService.handleEvent(eventId, "INVENTORY_CONFIRM", orderNo, null, items);
        // 不同消息 ID 对应同一业务操作：操作状态机幂等。
        commandService.handleEvent(UUID.randomUUID().toString(),
                "INVENTORY_CONFIRM", orderNo, null, items);
        assertAvailable(skuId, 8, 0);
    }

    @Test
    void confirmBeforeReserveIsRejectedWithoutStockChange() {
        Long skuId = seedStock(10);
        String orderNo = "EARLY_" + System.nanoTime();
        assertThatThrownBy(() -> commandService.handleEvent(UUID.randomUUID().toString(),
                "INVENTORY_CONFIRM", orderNo, null, List.of(new StockItem(skuId, 1))))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(InventoryErrorCode.STOCK_OPERATION_CONFLICT.code());
        assertAvailable(skuId, 10, 0);
    }

    @Test
    void duplicateReleaseMessageDoesNotDoubleRelease() {
        Long skuId = seedStock(10);
        String orderNo = "REL_" + System.nanoTime();
        commandService.reserve(command(orderNo, skuId, 3));
        String eventId = UUID.randomUUID().toString();
        List<StockItem> items = List.of(new StockItem(skuId, 3));
        commandService.handleEvent(eventId, "INVENTORY_RELEASE", orderNo, null, items);
        commandService.handleEvent(eventId, "INVENTORY_RELEASE", orderNo, null, items);
        commandService.handleEvent(UUID.randomUUID().toString(),
                "INVENTORY_RELEASE", orderNo, null, items);
        assertAvailable(skuId, 10, 0);
    }
}
