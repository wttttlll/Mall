package com.mallagent.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mallagent.module.inventory.api.InventoryEventRecorder;
import com.mallagent.module.inventory.api.InventoryStockClient;
import com.mallagent.module.inventory.api.dto.InventoryCommandEvent;
import com.mallagent.module.inventory.api.dto.StockCommand;
import com.mallagent.module.inventory.api.dto.StockItem;
import com.mallagent.module.inventory.api.dto.StockRestoreCommand;
import com.mallagent.module.order.api.TradeOrderStatusClient;
import com.mallagent.module.aftersale.mapper.AfterSaleOrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@Profile("!test")
@Slf4j
@RequiredArgsConstructor
public class OutboxInventoryEventRecorder implements InventoryEventRecorder {

    private final OutboxEventMapper outboxEventMapper;
    private final ObjectMapper objectMapper;
    private final InventoryStockClient inventoryStockClient;
    private final TradeOrderStatusClient tradeOrderStatusClient;
    private final AfterSaleOrderMapper afterSaleOrderMapper;

    @org.springframework.beans.factory.annotation.Value("${mallagent.test.outbox-only:false}")
    private boolean outboxOnly;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void recordConfirm(String orderNo, List<StockItem> items) {
        String eventId = record("INVENTORY_CONFIRM", orderNo, null, items);
        if (!outboxOnly) {
            afterCommit(() -> confirmNow(eventId, orderNo, items));
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void recordRelease(String orderNo, List<StockItem> items) {
        String eventId = record("INVENTORY_RELEASE", orderNo, null, items);
        if (!outboxOnly) {
            afterCommit(() -> releaseNow(eventId, orderNo, items));
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void recordRestore(String afterSaleNo, String orderNo, List<StockItem> items) {
        String eventId = record("INVENTORY_RESTORE", afterSaleNo, orderNo, items);
        if (!outboxOnly) {
            afterCommit(() -> restoreNow(eventId, afterSaleNo, orderNo, items));
        }
    }

    private String record(String type, String bizNo, String refBizNo, List<StockItem> items) {
        InventoryCommandEvent event = new InventoryCommandEvent(
                UUID.randomUUID().toString(), type, bizNo, refBizNo, items, null,
                Instant.now(), 1);
        OutboxEvent outbox = new OutboxEvent();
        outbox.setEventId(event.eventId());
        outbox.setEventType(type);
        outbox.setBusinessType("INVENTORY");
        outbox.setBizNo(bizNo);
        outbox.setRefBizNo(refBizNo);
        try {
            outbox.setPayload(objectMapper.writeValueAsString(event));
        } catch (Exception ex) {
            throw new IllegalStateException("Outbox event serialization failed", ex);
        }
        outbox.setStatus("PENDING");
        outbox.setRetryCount(0);
        outboxEventMapper.insert(outbox);
        return event.eventId();
    }

    private void confirmNow(String eventId, String orderNo, List<StockItem> items) {
        try {
            inventoryStockClient.confirm(new StockCommand(orderNo, items));
            tradeOrderStatusClient.updateInventoryStatus(orderNo, "CONFIRMED");
            outboxEventMapper.markPublishedByEventId(eventId);
        } catch (Exception ex) {
            log.warn("即时库存确认失败，保留 Outbox 重试 orderNo={}", orderNo, ex);
        }
    }

    private void releaseNow(String eventId, String orderNo, List<StockItem> items) {
        try {
            inventoryStockClient.release(new StockCommand(orderNo, items));
            tradeOrderStatusClient.updateInventoryStatus(orderNo, "RELEASED");
            outboxEventMapper.markPublishedByEventId(eventId);
        } catch (Exception ex) {
            log.warn("即时库存释放失败，保留 Outbox 重试 orderNo={}", orderNo, ex);
        }
    }

    private void restoreNow(String eventId,
                            String afterSaleNo,
                            String orderNo,
                            List<StockItem> items) {
        try {
            inventoryStockClient.restore(new StockRestoreCommand(afterSaleNo, orderNo, items));
            afterSaleOrderMapper.updateInventoryStatus(afterSaleNo, "RESTORED", null, 0, null);
            outboxEventMapper.markPublishedByEventId(eventId);
        } catch (Exception ex) {
            log.warn("即时库存回补失败，保留 Outbox 重试 afterSaleNo={}", afterSaleNo, ex);
        }
    }

    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
