package com.techmap.aiservice.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** V2 uses new queues; arguments on the existing legacy queue are never changed. */
@Configuration
@ConditionalOnProperty(name = "app.embedding-sync.enabled", havingValue = "true")
public class EmbeddingV2Topology {
    public static final String MAIN_QUEUE = "ai.ingest.node.v2.queue";
    public static final String RETRY_QUEUE = "ai.ingest.node.v2.retry";
    public static final String DEAD_QUEUE = "ai.ingest.node.v2.dead";
    public static final String DEAD_EXCHANGE = "ai.events.ingest.v2.dlx";
    public static final String ROUTING_KEY = "ingest.node.v2";

    @Bean DirectExchange embeddingV2DeadExchange() { return new DirectExchange(DEAD_EXCHANGE, true, false); }
    @Bean Queue embeddingV2Queue() {
        return QueueBuilder.durable(MAIN_QUEUE).deadLetterExchange(DEAD_EXCHANGE).deadLetterRoutingKey("failed").build();
    }
    @Bean Queue embeddingV2DeadQueue() { return QueueBuilder.durable(DEAD_QUEUE).build(); }
    @Bean Queue embeddingV2RetryQueue(@Value("${rabbitmq.exchange.ai-events}") String exchange,
            @Value("${app.embedding-sync.retry-delay-ms:30000}") int delay) {
        if (delay < 1000) throw new IllegalArgumentException("Embedding retry delay must be at least 1000 ms");
        return QueueBuilder.durable(RETRY_QUEUE).ttl(delay).deadLetterExchange(exchange).deadLetterRoutingKey(ROUTING_KEY).build();
    }
    @Bean Binding embeddingV2Binding(@Qualifier("embeddingV2Queue") Queue queue,
            @Qualifier("aiEventsExchange") DirectExchange exchange) {
        return BindingBuilder.bind(queue).to(exchange).with(ROUTING_KEY);
    }
    @Bean Binding embeddingV2DeadBinding(@Qualifier("embeddingV2DeadQueue") Queue queue,
            @Qualifier("embeddingV2DeadExchange") DirectExchange exchange) {
        return BindingBuilder.bind(queue).to(exchange).with("failed");
    }
}
