package com.mallagent.trade.outbox;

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
    @Value("${MALLAGENT_TEST_FAILPOINT_OUTBOX_AFTER_ACK:false}")
    private boolean failpointAfterAck;

    @jakarta.annotation.PostConstruct
    void configureConverter() {
        rabbitTemplate.setMessageConverter(new Jackson2JsonMessageConverter());
        rabbitTemplate.setMandatory(true);
    }

    @Scheduled(fixedDelayString = "${mallagent.outbox.scan-interval-ms:1000}")
    public void publishDue() {
        outboxEventMapper.recoverExpiredLeases();
        List<OutboxEvent> due = outboxEventMapper.selectDue(50);
        for (OutboxEvent event : due) {
            String leaseToken = java.util.UUID.randomUUID().toString();
            if (outboxEventMapper.claim(event.getId(), leaseToken) != 1) {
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
                if (correlation.getReturned() != null) {
                    throw new IllegalStateException("RabbitMQ unroutable: "
                            + correlation.getReturned().getReplyText());
                }
                if (failpointAfterAck && markFailpointOnce()) {
                    Runtime.getRuntime().halt(99);
                }
                outboxEventMapper.markPublished(event.getId(), leaseToken);
            } catch (Exception ex) {
                log.warn("Outbox 发布失败 id={} bizNo={}", event.getId(), event.getBizNo(), ex);
                outboxEventMapper.markFailed(event.getId(), leaseToken,
                        ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
            }
        }
    }

    private boolean markFailpointOnce() {
        try {
            java.nio.file.Path marker = java.nio.file.Path.of("/tmp/phase51-outbox-failpoint-used");
            if (java.nio.file.Files.exists(marker)) {
                return false;
            }
            java.nio.file.Files.createFile(marker);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }
}
