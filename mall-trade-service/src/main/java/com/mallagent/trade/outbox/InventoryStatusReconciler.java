package com.mallagent.trade.outbox;

import com.mallagent.module.inventory.api.InventoryStockClient;
import com.mallagent.module.order.mapper.OrderInfoMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 订单库存状态对账：Outbox 消费完成后回写订单可观测状态。
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class InventoryStatusReconciler {

    private final OrderInfoMapper orderInfoMapper;
    private final InventoryStockClient inventoryStockClient;

    @Scheduled(fixedDelayString = "${mallagent.inventory.reconcile-interval-ms:2000}")
    public void reconcile() {
        reconcile("PENDING_CONFIRM", "CONFIRMED");
        reconcile("PENDING_RELEASE", "RELEASED");
    }

    private void reconcile(String pending, String done) {
        List<String> orderNos = orderInfoMapper.selectOrderNosByInventoryStatus(pending, 100);
        for (String orderNo : orderNos) {
            try {
                String status = inventoryStockClient.operation("ORDER", orderNo).status();
                if (done.equals(status)) {
                    orderInfoMapper.updateInventoryStatus(orderNo, done);
                }
            } catch (Exception ex) {
                log.debug("库存状态对账暂不可用 orderNo={} pending={}", orderNo, pending);
            }
        }
    }
}
