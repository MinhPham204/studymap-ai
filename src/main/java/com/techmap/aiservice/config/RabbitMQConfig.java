package com.techmap.aiservice.config;

import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RabbitMQConfig {
    // exchange
    @Value("${rabbitmq.exchange.ai-events}")
    String aiEventsExchange;
    @Value("${rabbitmq.exchange.ai-events-dlx}")
    String aiEventsExchangeDLX;

    // ingest node
    @Value("${rabbitmq.queue.ai-ingest-node}")
    String aiIngestNodeQueue;
    @Value("${rabbitmq.exchange.ai-events-dlx}")
    String aiIngestNodeQueueDLX;
    @Value("${rabbitmq.routing-key.ai-ingest-node}")
    String aiIngestRoutingKey;

    // roadmap generation completed (payment hook)
    @Value("${rabbitmq.exchange.roadmap:roadmap.exchange}")
    String roadmapExchange;

    // payment hook — consumer is payment-service (phase 2)
    private static final String GENERATION_COMPLETED_QUEUE = "roadmap.generation.completed.queue";
    private static final String GENERATION_COMPLETED_ROUTING_KEY = "roadmap.generation.completed";

    // main exchange
    @Bean
    public DirectExchange aiEventsExchange() {
        return new DirectExchange(aiEventsExchange);
    }

    //  queue ingest node
    @Bean
    public Queue aiIngestNodeQueue() {
        return new Queue(aiIngestNodeQueue);
    }

    @Bean
    public Binding aiIngestNodeBinding() {
        return BindingBuilder.bind(aiIngestNodeQueue())
                .to(aiEventsExchange())
                .with(aiIngestRoutingKey);
    }

    // ========== ROADMAP EXCHANGE + GENERATION COMPLETED (payment hook) ==========
    @Bean
    public TopicExchange roadmapExchange() {
        return new TopicExchange(roadmapExchange, true, false);
    }


    @Bean
    public Queue generationCompletedQueue() {
        return new Queue(GENERATION_COMPLETED_QUEUE, true);
    }

    @Bean
    public Binding generationCompletedBinding() {
        return BindingBuilder.bind(generationCompletedQueue())
                .to(roadmapExchange())
                .with(GENERATION_COMPLETED_ROUTING_KEY);
    }

    // ========== MESSAGE CONVERTER ==========
    // Chuyển đổi object thành json khi gửi và nhận sự kiện
    @Bean
    public MessageConverter messageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory) {
        RabbitTemplate rabbitTemplate = new RabbitTemplate(connectionFactory);
        rabbitTemplate.setMessageConverter(messageConverter());
        return rabbitTemplate;
    }
}
