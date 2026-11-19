package com.mallagent.client;

import com.mallagent.common.error.CommonErrorCode;
import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.inventory.api.InventoryStockApi;
import com.mallagent.module.inventory.api.InventoryStockClient;
import com.mallagent.module.inventory.api.dto.StockCommand;
import com.mallagent.module.inventory.api.dto.StockRestoreCommand;
import com.mallagent.module.inventory.api.dto.StockSnapshot;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;

@Service
@Profile("!test")
@RequiredArgsConstructor
public class InventoryStockApiFeignAdapter implements InventoryStockApi {

    private final InventoryStockClient client;

    @Override
    public void lock(StockCommand command) {
        call(() -> client.reserve(command));
    }

    @Override
    public void deduct(StockCommand command) {
        call(() -> client.confirm(command));
    }

    @Override
    public void release(StockCommand command) {
        call(() -> client.release(command));
    }

    @Override
    public void restore(StockRestoreCommand command) {
        call(() -> client.restore(command));
    }

    @Override
    public List<StockSnapshot> findStocks(Collection<Long> skuIds) {
        try {
            List<StockSnapshot> snapshots = client.findStocks(skuIds);
            return snapshots == null ? List.of() : snapshots;
        } catch (FeignException ex) {
            throw unavailable(ex);
        }
    }

    private void call(Runnable action) {
        try {
            action.run();
        } catch (FeignException ex) {
            throw unavailable(ex);
        }
    }

    private BusinessException unavailable(FeignException ex) {
        return new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE,
                "库存服务暂不可用", ex);
    }
}
