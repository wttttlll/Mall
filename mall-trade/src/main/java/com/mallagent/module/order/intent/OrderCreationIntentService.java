package com.mallagent.module.order.intent;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderCreationIntentService {

    private final OrderCreationIntentMapper mapper;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void begin(Long userId, String key, String orderNo, String payload) {
        OrderCreationIntent intent = new OrderCreationIntent();
        intent.setOrderNo(orderNo);
        intent.setUserId(userId);
        intent.setIdempotencyKey(key);
        intent.setStatus("RESERVING");
        intent.setPayload(payload);
        try {
            mapper.insert(intent);
        } catch (DuplicateKeyException ignored) {
            // 同一幂等键的并发请求复用已有意图。
        }
    }

    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void complete(String orderNo) {
        mapper.updateStatus(orderNo, "COMPLETED", null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void abort(String orderNo, String error) {
        mapper.updateStatus(orderNo, "ABORTED", error);
    }
}
