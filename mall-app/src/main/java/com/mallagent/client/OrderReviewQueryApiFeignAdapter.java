package com.mallagent.client;
import com.mallagent.module.order.api.OrderReviewQueryApi;
import com.mallagent.module.order.api.OrderReviewQueryClient;
import com.mallagent.module.order.api.dto.ReviewableOrderItem;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import java.util.Optional;
@Service @Profile("!test") @RequiredArgsConstructor
public class OrderReviewQueryApiFeignAdapter implements OrderReviewQueryApi {
    private final OrderReviewQueryClient client;
    public Optional<ReviewableOrderItem> findCompletedOrderItem(Long userId, String orderNo, Long skuId) {
        try { return Optional.ofNullable(client.reviewItem(orderNo, userId, skuId)); }
        catch (FeignException.NotFound ex) { return Optional.empty(); }
        catch (FeignException ex) { throw new com.mallagent.common.exception.BusinessException(com.mallagent.common.error.CommonErrorCode.SERVICE_UNAVAILABLE, "交易服务暂不可用", ex); }
    }
}
