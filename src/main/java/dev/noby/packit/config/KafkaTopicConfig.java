package dev.noby.packit.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicConfig {
    private final int replicationFactor;

    public KafkaTopicConfig(@Value("${packit.kafka.replication-factor:1}") int replicationFactor) {
        if (replicationFactor < 1 || replicationFactor > 3) {
            throw new IllegalArgumentException("packit.kafka.replication-factor debe estar entre 1 y 3");
        }
        this.replicationFactor = replicationFactor;
    }

    @Bean NewTopic packageEventsTopic() { return topic("packit.package.events"); }
    @Bean NewTopic documentCommandsTopic() { return topic("packit.document.commands"); }
    @Bean NewTopic alertsTopic() { return topic("packit.alerts"); }
    @Bean NewTopic packageEventsDlt() { return topic("packit.package.events.DLT"); }
    @Bean NewTopic documentCommandsDlt() { return topic("packit.document.commands.DLT"); }

    private NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(3).replicas(replicationFactor).build();
    }
}
