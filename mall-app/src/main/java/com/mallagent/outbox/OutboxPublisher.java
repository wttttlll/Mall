package com.mallagent.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mallagent.module.inventory.api.dto.InventoryCommandEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class OutboxPublisher {

    private final OutboxEventMapper outboxEventMapper;
    private final ObjectMapper objectMapper;
    private final RabbitTemplate rabbitTemplate;

    @Value("${INVENTORY_MQ_EXCHANGE:mallagent.inventory.exchange}")
    private String exchange;
    @Value("${INVENTORY_MQ_ROUTING_KEY:inventory.command}")
    private String routingKey;

    @jakarta.annotation.PostConstruct
    void configureConverter() {
        rabbitTemplate.setMessageConverter(new Jackson2JsonMessageConverter());
    }

    @Scheduled(fixedDelayString = "${mallagent.outbox.scan-interval-ms:1000}")
    public void publishDue() {
        outboxEventMapper.recoverExpiredLeases();
        List<OutboxEvent> due = outboxEventMapper.selectDue(50);
        for (OutboxEvent event : due) {
            if (outboxEventMapper.claim(event.getId()) != 1) {
                continue;
            }
            try {
                InventoryCommandEvent payload = objectMapper.readValue(
                        event.getPayload(), InventoryCommandEvent.class);
                CorrelationData correlation = new CorrelationData(event.getEventId());
                rabbitTemplate.convertAndSend(exchange, routingKey, payload, correlation);
                CorrelationData.Confirm confirm = correlation.getFuture()
                        .get(3, TimeUnit.SECONDS);
                if (!confirm.isAck()) {
                    throw new IllegalStateException("RabbitMQ NACK: " + confirm.getReason());
                }
                outboxEventMapper.markPublished(event.getId());
            } catch (Exception ex) {
                log.warn("Outbox 发布失败 id={} bizNo={}", event.getId(), event.getBizNo(), ex);
                outboxEventMapper.markFailed(event.getId(),
                        ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
            }
        }
    }
}
