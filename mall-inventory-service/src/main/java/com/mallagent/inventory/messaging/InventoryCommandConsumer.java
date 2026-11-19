package com.mallagent.inventory.messaging;

import com.mallagent.inventory.internal.InventoryCommandService;
import com.mallagent.module.inventory.api.dto.InventoryCommandEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.retry.support.RetryTemplate;

@Component
public class InventoryCommandConsumer {

    private static final Logger log = LoggerFactory.getLogger(InventoryCommandConsumer.class);

    @org.springframework.beans.factory.annotation.Value("${MALLAGENT_TEST_FAILPOINTS_ENABLED:false}")
    private boolean testFailpointsEnabled;
    @org.springframework.beans.factory.annotation.Value("${MALLAGENT_TEST_FAILPOINT_CONSUMER_AFTER_COMMIT:false}")
    private boolean failpointAfterCommit;

    private final InventoryCommandService commandService;
    private final RetryTemplate retryTemplate = RetryTemplate.builder()
            .maxAttempts(3)
            .fixedBackoff(500)
            .build();

    public InventoryCommandConsumer(InventoryCommandService commandService) {
        this.commandService = commandService;
    }

    @RabbitListener(
            queues = "${mallagent.inventory.mq.queue:mallagent.inventory.command.queue}",
            containerFactory = "inventoryListenerFactory"
    )
    public void onCommand(InventoryCommandEvent event) {
        log.info("收到库存命令 eventId={} type={} bizNo={}",
                event.eventId(), event.eventType(), event.bizNo());
        retryTemplate.execute(context -> {
            commandService.handleEvent(event.eventId(), event.eventType(), event.bizNo(),
                    event.refBizNo(), event.items());
            return null;
        });
        if (testFailpointsEnabled && failpointAfterCommit && markFailpointOnce()) {
            Runtime.getRuntime().halt(98);
        }
    }

    private boolean markFailpointOnce() {
        try {
            java.nio.file.Path marker = java.nio.file.Path.of("/tmp/phase51-consumer-failpoint-used");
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
