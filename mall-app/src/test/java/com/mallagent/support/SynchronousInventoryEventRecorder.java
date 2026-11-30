package com.mallagent.support;

import com.mallagent.module.inventory.api.InventoryEventRecorder;
import com.mallagent.module.inventory.api.InventoryStockApi;
import com.mallagent.module.inventory.api.dto.StockCommand;
import com.mallagent.module.inventory.api.dto.StockItem;
import com.mallagent.module.inventory.api.dto.StockRestoreCommand;
import com.mallagent.module.order.mapper.OrderInfoMapper;
import com.mallagent.module.aftersale.mapper.AfterSaleOrderMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

/**
 * 测试环境同步库存命令，保留原“支付后立即可见库存变化”的测试语义。
 * 生产使用 Outbox + RabbitMQ。
 */
@Component
@Profile("test")
public class SynchronousInventoryEventRecorder implements InventoryEventRecorder {

    private final InventoryStockApi inventoryStockApi;
    private final OrderInfoMapper orderInfoMapper;
    private final AfterSaleOrderMapper afterSaleOrderMapper;

    public SynchronousInventoryEventRecorder(InventoryStockApi inventoryStockApi,
                                             OrderInfoMapper orderInfoMapper,
                                             AfterSaleOrderMapper afterSaleOrderMapper) {
        this.inventoryStockApi = inventoryStockApi;
        this.orderInfoMapper = orderInfoMapper;
        this.afterSaleOrderMapper = afterSaleOrderMapper;
    }

    @Override
    public void recordConfirm(String orderNo, List<StockItem> items) {
        afterCommit(() -> {
            inventoryStockApi.deduct(new StockCommand(orderNo, items));
            orderInfoMapper.updateInventoryStatus(orderNo, "CONFIRMED");
        });
    }

    @Override
    public void recordRelease(String orderNo, List<StockItem> items) {
        afterCommit(() -> {
            inventoryStockApi.release(new StockCommand(orderNo, items));
            orderInfoMapper.updateInventoryStatus(orderNo, "RELEASED");
        });
    }

    @Override
    public void recordRestore(String afterSaleNo, String orderNo, List<StockItem> items) {
        afterCommit(() -> {
            inventoryStockApi.restore(new StockRestoreCommand(afterSaleNo, orderNo, items));
            afterSaleOrderMapper.updateInventoryStatus(afterSaleNo, "RESTORED", null, 0, null);
        });
    }

    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        action.run();
                    } catch (RuntimeException ex) {
                        // 测试环境同步补偿失败不覆盖已提交的业务事实；生产由 Outbox 重试。
                        org.slf4j.LoggerFactory.getLogger(SynchronousInventoryEventRecorder.class)
                                .warn("同步库存补偿失败，保留已提交业务状态", ex);
                    }
                }
            });
        } else {
            try {
                action.run();
            } catch (RuntimeException ex) {
                org.slf4j.LoggerFactory.getLogger(SynchronousInventoryEventRecorder.class)
                        .warn("同步库存补偿失败，保留已提交业务状态", ex);
            }
        }
    }
}
