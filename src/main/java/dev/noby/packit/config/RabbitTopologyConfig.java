package dev.noby.packit.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitTopologyConfig {
    public static final String DOCUMENT_EXCHANGE = "packit.document.commands";
    public static final String DOCUMENT_DLX = "packit.document.commands.dlx";

    @Bean TopicExchange documentExchange() { return new TopicExchange(DOCUMENT_EXCHANGE, true, false); }
    @Bean DirectExchange documentDeadLetterExchange() { return new DirectExchange(DOCUMENT_DLX, true, false); }

    @Bean Queue intakeQueue() { return QueueBuilder.durable("documents.intake")
            .deadLetterExchange(DOCUMENT_DLX).deadLetterRoutingKey("documents.intake.dlq").build(); }
    @Bean Queue dispatchQueue() { return QueueBuilder.durable("documents.dispatch")
            .deadLetterExchange(DOCUMENT_DLX).deadLetterRoutingKey("documents.dispatch.dlq").build(); }
    @Bean Queue deliveryQueue() { return QueueBuilder.durable("documents.delivery")
            .deadLetterExchange(DOCUMENT_DLX).deadLetterRoutingKey("documents.delivery.dlq").build(); }
    @Bean Queue intakeDlq() { return QueueBuilder.durable("documents.intake.dlq").build(); }
    @Bean Queue dispatchDlq() { return QueueBuilder.durable("documents.dispatch.dlq").build(); }
    @Bean Queue deliveryDlq() { return QueueBuilder.durable("documents.delivery.dlq").build(); }

    @Bean Binding intakeBinding(Queue intakeQueue, TopicExchange documentExchange) {
        return BindingBuilder.bind(intakeQueue).to(documentExchange).with("document.intake");
    }
    @Bean Binding dispatchBinding(Queue dispatchQueue, TopicExchange documentExchange) {
        return BindingBuilder.bind(dispatchQueue).to(documentExchange).with("document.dispatch");
    }
    @Bean Binding deliveryBinding(Queue deliveryQueue, TopicExchange documentExchange) {
        return BindingBuilder.bind(deliveryQueue).to(documentExchange).with("document.delivery");
    }
    @Bean Binding intakeDlqBinding(Queue intakeDlq, DirectExchange documentDeadLetterExchange) {
        return BindingBuilder.bind(intakeDlq).to(documentDeadLetterExchange).with("documents.intake.dlq");
    }
    @Bean Binding dispatchDlqBinding(Queue dispatchDlq, DirectExchange documentDeadLetterExchange) {
        return BindingBuilder.bind(dispatchDlq).to(documentDeadLetterExchange).with("documents.dispatch.dlq");
    }
    @Bean Binding deliveryDlqBinding(Queue deliveryDlq, DirectExchange documentDeadLetterExchange) {
        return BindingBuilder.bind(deliveryDlq).to(documentDeadLetterExchange).with("documents.delivery.dlq");
    }
}
