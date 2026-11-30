package com.mallagent.trade.outbox;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mallagent.module.inventory.api.InventoryStockClient;
import com.mallagent.module.inventory.api.dto.StockCommand;
import com.mallagent.module.inventory.api.dto.StockItem;
import com.mallagent.module.order.intent.OrderCreationIntent;
import com.mallagent.module.order.intent.OrderCreationIntentMapper;
import com.mallagent.module.order.mapper.OrderInfoMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 恢复长时间停留在 RESERVING 的订单意图：已落单则完成，否则释放孤立预留。
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class OrderIntentReconciler {

    private final OrderCreationIntentMapper intentMapper;
    private final OrderInfoMapper orderInfoMapper;
    private final InventoryStockClient inventoryStockClient;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Value("${mallagent.order.intent-stale-seconds:60}")
    private int staleSeconds;

    @Scheduled(fixedDelayString = "${mallagent.order.intent-reconcile-interval-ms:5000}")
    public void reconcile() {
        for (OrderCreationIntent intent : intentMapper.selectStaleReserving(staleSeconds)) {
            try {
                if (orderInfoMapper.selectByOrderNo(intent.getOrderNo()) != null) {
                    intentMapper.updateStatus(intent.getOrderNo(), "COMPLETED", null);
                    continue;
                }
                String status = inventoryStockClient.operation("ORDER", intent.getOrderNo()).status();
                if ("RESERVED".equals(status)) {
                    List<StockItem> items = objectMapper.readValue(
                            intent.getPayload(), new TypeReference<>() {
                            });
                    inventoryStockClient.release(new StockCommand(intent.getOrderNo(), items));
                }
                intentMapper.updateStatus(intent.getOrderNo(), "ABORTED",
                        "order intent stale; inventory reconciled");
            } catch (Exception ex) {
                log.warn("订单意图恢复失败 orderNo={}", intent.getOrderNo(), ex);
            }
        }
    }
}
