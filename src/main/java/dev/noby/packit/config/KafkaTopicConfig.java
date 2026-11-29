package dev.noby.packit.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicConfig {
    @Bean NewTopic packageEventsTopic() { return TopicBuilder.name("packit.package.events").partitions(3).replicas(1).build(); }
    @Bean NewTopic documentCommandsTopic() { return TopicBuilder.name("packit.document.commands").partitions(3).replicas(1).build(); }
    @Bean NewTopic alertsTopic() { return TopicBuilder.name("packit.alerts").partitions(3).replicas(1).build(); }
    @Bean NewTopic packageEventsDlt() { return TopicBuilder.name("packit.package.events.DLT").partitions(3).replicas(1).build(); }
    @Bean NewTopic documentCommandsDlt() { return TopicBuilder.name("packit.document.commands.DLT").partitions(3).replicas(1).build(); }
}
