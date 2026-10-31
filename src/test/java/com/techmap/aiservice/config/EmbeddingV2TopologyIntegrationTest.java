package com.techmap.aiservice.config;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import static org.assertj.core.api.Assertions.*;

/** Opt-in only against a dedicated disposable local RabbitMQ container. */
@EnabledIfEnvironmentVariable(named = "EMBEDDING_TEST_RABBIT_PORT", matches = "[0-9]+")
class EmbeddingV2TopologyIntegrationTest {
    @Test void v2RoutesWithoutChangingLegacyQueue() {
        int port = Integer.parseInt(System.getenv("EMBEDDING_TEST_RABBIT_PORT"));
        if (port <= 0 || port > 65535) throw new IllegalArgumentException("Invalid test port");
        var factory = new CachingConnectionFactory("127.0.0.1", port);
        factory.setUsername("embedding_test");
        factory.setPassword("embedding-local-only");
        factory.setVirtualHost("embedding_isolated_test");
        try {
            var admin = new RabbitAdmin(factory);
            var topology = new EmbeddingV2Topology();
            var exchange = new DirectExchange("ai.events.exchange", true, false);
            var legacy = QueueBuilder.durable("ai.ingest.node.queue").maxLength(17).build();
            admin.declareExchange(exchange);
            admin.declareQueue(legacy);
            admin.declareExchange(topology.embeddingV2DeadExchange());
            admin.declareQueue(topology.embeddingV2Queue());
            admin.declareQueue(topology.embeddingV2RetryQueue(exchange.getName(), 1000));
            admin.declareQueue(topology.embeddingV2DeadQueue());
            admin.declareBinding(topology.embeddingV2Binding(topology.embeddingV2Queue(), exchange));
            admin.declareBinding(topology.embeddingV2DeadBinding(topology.embeddingV2DeadQueue(), topology.embeddingV2DeadExchange()));
            // Redeclaring unchanged legacy queue fails if its arguments were modified by v2.
            assertThat(admin.declareQueue(legacy)).isNotNull();
            var template = new RabbitTemplate(factory);
            template.convertAndSend(exchange.getName(), EmbeddingV2Topology.ROUTING_KEY, "fixture");
            assertThat(template.receiveAndConvert(EmbeddingV2Topology.MAIN_QUEUE, Duration.ofSeconds(3).toMillis())).isEqualTo("fixture");
            assertThat(template.receiveAndConvert(legacy.getName(), 200)).isNull();
            template.convertAndSend(exchange.getName(), EmbeddingV2Topology.ROUTING_KEY, "reject-fixture");
            template.execute(channel -> {
                var delivery = channel.basicGet(EmbeddingV2Topology.MAIN_QUEUE, false);
                assertThat(delivery).isNotNull();
                channel.basicReject(delivery.getEnvelope().getDeliveryTag(), false);
                return null;
            });
            assertThat(template.receiveAndConvert(EmbeddingV2Topology.DEAD_QUEUE, 3000)).isEqualTo("reject-fixture");
            template.convertAndSend("", EmbeddingV2Topology.RETRY_QUEUE, "retry-fixture");
            assertThat(template.receiveAndConvert(EmbeddingV2Topology.MAIN_QUEUE, 5000)).isEqualTo("retry-fixture");
        } finally { factory.destroy(); }
    }
}
