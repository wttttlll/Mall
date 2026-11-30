package com.mallagent.client;
import com.mallagent.module.order.api.OrderAfterSaleQueryApi;
import com.mallagent.module.order.api.OrderAfterSaleQueryClient;
import com.mallagent.module.order.api.dto.AfterSaleOrderView;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import java.util.Optional;
@Service @Profile("!test") @RequiredArgsConstructor
public class OrderAfterSaleQueryApiFeignAdapter implements OrderAfterSaleQueryApi {
    private final OrderAfterSaleQueryClient client;
    public Optional<AfterSaleOrderView> findOrder(String orderNo) {
        try { return Optional.ofNullable(client.findOrder(orderNo)); }
        catch (FeignException.NotFound ex) { return Optional.empty(); }
        catch (FeignException ex) { throw new com.mallagent.common.exception.BusinessException(com.mallagent.common.error.CommonErrorCode.SERVICE_UNAVAILABLE, "交易服务暂不可用", ex); }
    }
}
