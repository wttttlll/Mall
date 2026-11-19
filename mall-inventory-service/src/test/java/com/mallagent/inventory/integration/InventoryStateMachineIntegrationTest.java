package com.mallagent.inventory.integration;

import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.inventory.api.dto.StockCommand;
import com.mallagent.module.inventory.api.dto.StockItem;
import com.mallagent.module.inventory.api.dto.StockRestoreCommand;
import com.mallagent.module.inventory.error.InventoryErrorCode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryStateMachineIntegrationTest extends AbstractInventoryServiceIntegrationTest {

    @Test
    void reserveConfirmRestoreFlow() {
        Long skuId = seedStock(20);
        String orderNo = "ORDER_" + System.nanoTime();
        commandService.reserve(command(orderNo, skuId, 3));
        assertAvailable(skuId, 17, 3);
        commandService.confirm(command(orderNo, skuId, 3));
        assertAvailable(skuId, 17, 0);
        commandService.restore(new StockRestoreCommand("AS_" + orderNo, orderNo,
                List.of(new StockItem(skuId, 3))));
        assertAvailable(skuId, 20, 0);
        // 重复回补不增加库存。
        commandService.restore(new StockRestoreCommand("AS_" + orderNo, orderNo,
                List.of(new StockItem(skuId, 3))));
        assertAvailable(skuId, 20, 0);
    }

    @Test
    void releaseRestoresAvailableAndIsIdempotent() {
        Long skuId = seedStock(10);
        String orderNo = "ORDER_" + System.nanoTime();
        commandService.reserve(command(orderNo, skuId, 4));
        commandService.release(command(orderNo, skuId, 4));
        assertAvailable(skuId, 10, 0);
        commandService.release(command(orderNo, skuId, 4));
        assertAvailable(skuId, 10, 0);
        assertThatThrownBy(() -> commandService.confirm(command(orderNo, skuId, 4)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(InventoryErrorCode.STOCK_OPERATION_CONFLICT.code());
    }

    @Test
    void emptyRollbackBlocksLateReserve() {
        Long skuId = seedStock(10);
        String orderNo = "ORDER_" + System.nanoTime();
        commandService.release(command(orderNo, skuId, 2));
        assertAvailable(skuId, 10, 0);
        assertThatThrownBy(() -> commandService.reserve(command(orderNo, skuId, 2)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(InventoryErrorCode.STOCK_OPERATION_CONFLICT.code());
    }

    @Test
    void sameBusinessKeyWithDifferentParametersIsRejected() {
        Long skuId = seedStock(10);
        String orderNo = "ORDER_" + System.nanoTime();
        commandService.reserve(command(orderNo, skuId, 2));
        assertThatThrownBy(() -> commandService.reserve(command(orderNo, skuId, 3)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(InventoryErrorCode.STOCK_OPERATION_CONFLICT.code());
        assertAvailable(skuId, 8, 2);
    }

    @Test
    void multiSkuInsufficientRollsBackWholeReservation() {
        Long first = seedStock(5);
        Long second = seedStock(1);
        String orderNo = "ORDER_" + System.nanoTime();
        assertThatThrownBy(() -> commandService.reserve(new StockCommand(orderNo, List.of(
                new StockItem(first, 3), new StockItem(second, 2)))))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(InventoryErrorCode.STOCK_INSUFFICIENT.code());
        assertAvailable(first, 5, 0);
        assertAvailable(second, 1, 0);
        assertThatThrownBy(() -> commandService.status("ORDER", orderNo))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(InventoryErrorCode.STOCK_NOT_FOUND.code());
    }
}
