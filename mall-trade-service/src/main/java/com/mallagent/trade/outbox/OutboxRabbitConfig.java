package com.mallagent.trade.outbox;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("!test")
public class OutboxRabbitConfig {

    @Value("${INVENTORY_MQ_EXCHANGE:mallagent.inventory.exchange}")
    private String exchange;
    @Value("${INVENTORY_MQ_QUEUE:mallagent.inventory.command.queue}")
    private String queue;
    @Value("${INVENTORY_MQ_ROUTING_KEY:inventory.command}")
    private String routingKey;
    @Value("${INVENTORY_MQ_DLX:mallagent.inventory.dlx}")
    private String dlx;
    @Value("${INVENTORY_MQ_DLQ:mallagent.inventory.command.dlq}")
    private String dlq;

    @Bean
    public DirectExchange outboxInventoryExchange() {
        return new DirectExchange(exchange, true, false);
    }

    @Bean
    public DirectExchange outboxInventoryDlx() {
        return new DirectExchange(dlx, true, false);
    }

    @Bean
    public Queue outboxInventoryQueue() {
        return QueueBuilder.durable(queue)
                .withArgument("x-dead-letter-exchange", dlx)
                .withArgument("x-dead-letter-routing-key", queue + ".dead")
                .build();
    }

    @Bean
    public Queue outboxInventoryDeadQueue() {
        return QueueBuilder.durable(dlq).build();
    }

    @Bean
    public Binding outboxInventoryBinding() {
        return BindingBuilder.bind(outboxInventoryQueue())
                .to(outboxInventoryExchange()).with(routingKey);
    }

    @Bean
    public Binding outboxInventoryDeadBinding() {
        return BindingBuilder.bind(outboxInventoryDeadQueue())
                .to(outboxInventoryDlx()).with(queue + ".dead");
    }

    @Bean
    public Jackson2JsonMessageConverter outboxMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
