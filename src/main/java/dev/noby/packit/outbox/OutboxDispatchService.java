package dev.noby.packit.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class OutboxDispatchService {
    private static final Logger log = LoggerFactory.getLogger(OutboxDispatchService.class);
    private final JdbcTemplate jdbc; private final KafkaTemplate<String, Object> kafka;
    private final RabbitTemplate rabbit; private final JsonMapper mapper;
    private final int batchSize; private final long timeout;
    public OutboxDispatchService(JdbcTemplate jdbc, KafkaTemplate<String, Object> kafka,
            RabbitTemplate rabbit, JsonMapper mapper,
            @Value("${packit.outbox.publisher.batch-size:20}") int batchSize,
            @Value("${packit.outbox.publisher.confirm-timeout-ms:5000}") long timeout) {
        this.jdbc=jdbc; this.kafka=kafka; this.rabbit=rabbit; this.mapper=mapper; this.batchSize=batchSize; this.timeout=timeout;
    }
    @Transactional public int publishBatch() {
        List<Pending> rows=jdbc.query("SELECT event_id, exchange_name, routing_key, payload::text AS payload FROM outbox_events WHERE published_at IS NULL ORDER BY attempt_count, created_at, event_id LIMIT ? FOR UPDATE SKIP LOCKED",
                (rs,n)->new Pending((UUID)rs.getObject("event_id"),rs.getString("exchange_name"),rs.getString("routing_key"),rs.getString("payload")),batchSize);
        int count=0; for(Pending row:rows) try {
            JsonNode node=mapper.readTree(row.payload()); String key=node.path("packageId").asText("");
            String correlation=UUID.randomUUID().toString();
            org.slf4j.MDC.put("correlationId",correlation);
            if ("packit.package.events".equals(row.destination())) {
                org.apache.kafka.clients.producer.ProducerRecord<String,Object> record = new org.apache.kafka.clients.producer.ProducerRecord<>(row.destination(), key.isBlank()?null:key, mapper.readValue(row.payload(),Object.class));
                record.headers().add("X-Correlation-Id",correlation.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                kafka.send(record).get(timeout,TimeUnit.MILLISECONDS);
            } else if ("packit.document.commands".equals(row.destination())) {
                CorrelationData confirm = new CorrelationData(row.eventId().toString());
                MessageProperties properties = new MessageProperties();
                properties.setContentType("application/json");
                properties.setContentEncoding(StandardCharsets.UTF_8.name());
                properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                properties.setHeader("X-Correlation-Id", correlation);
                properties.setMessageId(row.eventId().toString());
                Message documentCommand = new Message(row.payload().getBytes(StandardCharsets.UTF_8), properties);
                rabbit.send(row.destination(), row.routingKey(), documentCommand, confirm);
                CorrelationData.Confirm result = confirm.getFuture().get(timeout,TimeUnit.MILLISECONDS);
                if (!result.isAck() || confirm.getReturned() != null) {
                    throw new IllegalStateException("RabbitMQ no confirmó el enrutamiento: " + result.getReason());
                }
            } else {
                throw new IllegalArgumentException("Destino de outbox no soportado: " + row.destination());
            }
            jdbc.update("UPDATE outbox_events SET published_at=clock_timestamp(), attempt_count=attempt_count+1,last_error=NULL WHERE event_id=?",row.eventId());
            log.info("Published outbox event {} to {} with key {}",row.eventId(),row.destination(),key); count++;
        } catch(Exception ex) { jdbc.update("UPDATE outbox_events SET attempt_count=attempt_count+1,last_error=? WHERE event_id=?",String.valueOf(ex.getMessage()),row.eventId()); log.warn("Outbox event {} remains pending for {}",row.eventId(),row.destination(),ex); if(ex instanceof InterruptedException) Thread.currentThread().interrupt(); break; }
        finally { org.slf4j.MDC.remove("correlationId"); }
        return count;
    }
    private record Pending(UUID eventId,String destination,String routingKey,String payload) {}
}
