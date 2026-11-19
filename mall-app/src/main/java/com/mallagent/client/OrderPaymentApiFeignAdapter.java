package com.mallagent.client;
import com.mallagent.common.error.CommonErrorCode;
import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.order.api.OrderPaymentApi;
import com.mallagent.module.order.api.OrderPaymentClient;
import com.mallagent.module.order.api.dto.OrderPaymentView;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
@Service @Profile("!test") @RequiredArgsConstructor
public class OrderPaymentApiFeignAdapter implements OrderPaymentApi {
    private final OrderPaymentClient client;
    public OrderPaymentView lockForPayment(String orderNo, Long userId) {
        try { return client.lockForPayment(orderNo, userId); }
        catch (FeignException.NotFound ex) { throw new BusinessException(CommonErrorCode.NOT_FOUND, "订单不存在"); }
        catch (FeignException ex) { throw unavailable(ex); }
    }
    public void markPaid(String orderNo, Long userId, LocalDateTime paidAt) {
        try { client.markPaid(orderNo, userId, paidAt.toString()); }
        catch (FeignException.Conflict ex) { throw new BusinessException(CommonErrorCode.CONFLICT, "订单状态冲突"); }
        catch (FeignException ex) { throw unavailable(ex); }
    }
    private BusinessException unavailable(FeignException ex) { return new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE, "交易服务暂不可用", ex); }
}
