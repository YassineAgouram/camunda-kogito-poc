package com.poc.camunda.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.util.HashMap;
import java.util.Map;

/**
 * Kafka Configuration — Camunda 7 (Epic 2.4)
 *
 * Topics créés au démarrage :
 *   - loan-notifications      : décisions finales vers systèmes externes
 *   - credit-scoring-request  : demandes de scoring (partagé avec Kogito)
 *   - credit-scoring-response : réponses de scoring
 *   - process-events          : événements de processus pour audit/Data Index
 */
@Configuration
public class KafkaConfig {

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    // ── Topics ────────────────────────────────────────────────
    @Bean
    public NewTopic loanNotificationsTopic() {
        return TopicBuilder.name("loan-notifications")
                .partitions(3)
                .replicas(1)
                .config("retention.ms", "604800000") // 7 jours
                .build();
    }

    @Bean
    public NewTopic creditScoringRequestTopic() {
        return TopicBuilder.name("credit-scoring-request")
                .partitions(3)
                .replicas(1)
                .config("retention.ms", "3600000") // 1 heure
                .build();
    }

    @Bean
    public NewTopic creditScoringResponseTopic() {
        return TopicBuilder.name("credit-scoring-response")
                .partitions(3)
                .replicas(1)
                .config("retention.ms", "3600000")
                .build();
    }

    @Bean
    public NewTopic processEventsTopic() {
        return TopicBuilder.name("process-events")
                .partitions(6)
                .replicas(1)
                .config("retention.ms", "2592000000") // 30 jours
                .config("cleanup.policy", "delete")
                .build();
    }

    // ── Producer Factory ──────────────────────────────────────
    @Bean
    public ProducerFactory<String, Object> producerFactory() {
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.RETRIES_CONFIG, 3);
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, "snappy");
        return new DefaultKafkaProducerFactory<>(config);
    }

    @Bean
    public KafkaTemplate<String, Object> kafkaTemplate() {
        return new KafkaTemplate<>(producerFactory());
    }
}
