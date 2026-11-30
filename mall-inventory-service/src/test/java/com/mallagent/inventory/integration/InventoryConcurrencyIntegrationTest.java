package com.mallagent.inventory.integration;

import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.inventory.api.dto.StockCommand;
import com.mallagent.module.inventory.api.dto.StockItem;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryConcurrencyIntegrationTest extends AbstractInventoryServiceIntegrationTest {

    @Test
    void oneHundredConcurrentReservationsNeverOversell() throws Exception {
        Long skuId = seedStock(100);
        int requests = 150;
        ExecutorService pool = Executors.newFixedThreadPool(40);
        CountDownLatch ready = new CountDownLatch(40);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < requests; i++) {
                String orderNo = "CONCURRENT_" + i + "_" + System.nanoTime();
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        commandService.reserve(new StockCommand(orderNo,
                                List.of(new StockItem(skuId, 1))));
                        return true;
                    } catch (BusinessException ex) {
                        return false;
                    }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            int success = 0;
            for (Future<Boolean> future : futures) {
                if (future.get(30, TimeUnit.SECONDS)) {
                    success++;
                }
            }
            assertThat(success).isEqualTo(100);
            assertAvailable(skuId, 0, 100);
        } finally {
            pool.shutdownNow();
        }
    }
}
