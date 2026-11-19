package com.mallagent.module.inventory.api;

import com.mallagent.module.inventory.api.dto.StockItem;

import java.util.List;

/**
 * 在订单/支付/售后本地事务内记录库存命令。
 *
 * <p>生产实现写入 Outbox；测试实现可直接调用本地库存状态机。</p>
 */
public interface InventoryEventRecorder {

    void recordConfirm(String orderNo, List<StockItem> items);

    void recordRelease(String orderNo, List<StockItem> items);

    void recordRestore(String afterSaleNo, String orderNo, List<StockItem> items);
}
