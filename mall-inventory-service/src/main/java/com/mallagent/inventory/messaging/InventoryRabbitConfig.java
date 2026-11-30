package com.mallagent.inventory.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.amqp.core.AcknowledgeMode;

@Configuration
public class InventoryRabbitConfig {

    @Value("${mallagent.inventory.mq.exchange:mallagent.inventory.exchange}")
    private String exchange;
    @Value("${mallagent.inventory.mq.queue:mallagent.inventory.command.queue}")
    private String queue;
    @Value("${mallagent.inventory.mq.routing-key:inventory.command}")
    private String routingKey;
    @Value("${mallagent.inventory.mq.dlx:mallagent.inventory.dlx}")
    private String dlx;
    @Value("${mallagent.inventory.mq.dlq:mallagent.inventory.command.dlq}")
    private String dlq;

    @Bean
    public DirectExchange inventoryExchange() {
        return new DirectExchange(exchange, true, false);
    }

    @Bean
    public DirectExchange inventoryDlx() {
        return new DirectExchange(dlx, true, false);
    }

    @Bean
    public Queue inventoryCommandQueue() {
        return QueueBuilder.durable(queue)
                .withArgument("x-dead-letter-exchange", dlx)
                .withArgument("x-dead-letter-routing-key", queue + ".dead")
                .build();
    }

    @Bean
    public Queue inventoryDeadQueue() {
        return QueueBuilder.durable(dlq).build();
    }

    @Bean
    public Binding inventoryBinding() {
        return BindingBuilder.bind(inventoryCommandQueue())
                .to(inventoryExchange()).with(routingKey);
    }

    @Bean
    public Binding inventoryDeadBinding() {
        return BindingBuilder.bind(inventoryDeadQueue())
                .to(inventoryDlx()).with(queue + ".dead");
    }

    @Bean
    public Jackson2JsonMessageConverter inventoryMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public SimpleRabbitListenerContainerFactory inventoryListenerFactory(
            ConnectionFactory connectionFactory,
            Jackson2JsonMessageConverter inventoryMessageConverter) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(inventoryMessageConverter);
        factory.setAcknowledgeMode(AcknowledgeMode.AUTO);
        factory.setDefaultRequeueRejected(false);
        factory.setMaxConcurrentConsumers(4);
        factory.setPrefetchCount(10);
        return factory;
    }
}
