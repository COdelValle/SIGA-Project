package cl.siga.msreportes.config;

import cl.siga.coreshare.dto.kafka.EventoAsistenciaKafka;
import cl.siga.coreshare.dto.kafka.EventoRendimientoKafka;
import cl.siga.coreshare.mensajeria.EventoInvalidoException;
import cl.siga.coreshare.mensajeria.NombresKafka;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.CooperativeStickyAssignor;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties.AckMode;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
@Slf4j
public class KafkaConsumerConfig {

    private static final int MAX_POLL_RECORDS = 100;
    private static final int SESSION_TIMEOUT_MS = 45_000;
    private static final int HEARTBEAT_INTERVAL_MS = 3_000;
    private static final int MAX_POLL_INTERVAL_MS = 300_000;
    private static final Duration TIMEOUT_ENVIO_DLT = Duration.ofSeconds(10);
    private final String bootstrapServers;
    private final int concurrencia;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    public KafkaConsumerConfig(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers,
            @Value("${siga.kafka.consumer.concurrency:1}") int concurrencia,
            KafkaTemplate<String, Object> kafkaTemplate) {
        if (concurrencia < 1) {
            throw new IllegalArgumentException(
                "siga.kafka.consumer.concurrency debe ser mayor o igual a 1.");
        }
        if (concurrencia > 3) {
            log.warn("siga.kafka.consumer.concurrency={} supera las 3 particiones; "
                + "los consumidores adicionales quedarán sin asignación.", concurrencia);
        }
        this.bootstrapServers = bootstrapServers;
        this.concurrencia = concurrencia;
        this.kafkaTemplate = kafkaTemplate;
    }

    @Bean
    public ConsumerFactory<String, EventoAsistenciaKafka> asistenciaConsumerFactory() {
        return consumerFactory(EventoAsistenciaKafka.class);
    }

    @Bean
    public ConsumerFactory<String, EventoRendimientoKafka> rendimientoConsumerFactory() {
        return consumerFactory(EventoRendimientoKafka.class);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, EventoAsistenciaKafka>
        asistenciaKafkaListenerContainerFactory() {
        return newFactory(asistenciaConsumerFactory());
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, EventoRendimientoKafka>
        rendimientoKafkaListenerContainerFactory() {
        return newFactory(rendimientoConsumerFactory());
    }

    private <T> ConsumerFactory<String, T> consumerFactory(Class<T> type) {
        JsonDeserializer<T> deserializer = new JsonDeserializer<>(type);
        deserializer.addTrustedPackages("cl.siga.coreshare.dto.kafka");
        deserializer.setUseTypeHeaders(false);
        Map<String, Object> properties = new HashMap<>();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, false);
        properties.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, MAX_POLL_RECORDS);
        properties.put(ConsumerConfig.SESSION_TIMEOUT_MS_CONFIG, SESSION_TIMEOUT_MS);
        properties.put(ConsumerConfig.HEARTBEAT_INTERVAL_MS_CONFIG, HEARTBEAT_INTERVAL_MS);
        properties.put(ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG, MAX_POLL_INTERVAL_MS);
        properties.put(ConsumerConfig.PARTITION_ASSIGNMENT_STRATEGY_CONFIG,
            CooperativeStickyAssignor.class.getName());
        return new DefaultKafkaConsumerFactory<>(
            properties,
            new ErrorHandlingDeserializer<>(new StringDeserializer()),
            new ErrorHandlingDeserializer<>(deserializer));
    }

    private <K, V> ConcurrentKafkaListenerContainerFactory<K, V> newFactory(
            ConsumerFactory<K, V> consumerFactory) {
        ConcurrentKafkaListenerContainerFactory<K, V> factory =
            new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setConcurrency(concurrencia);
        factory.setCommonErrorHandler(errorHandler());
        factory.getContainerProperties().setAckMode(AckMode.RECORD);
        factory.getContainerProperties().setMissingTopicsFatal(false);
        factory.getContainerProperties().setObservationEnabled(false);
        return factory;
    }

    DefaultErrorHandler errorHandler() {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
            kafkaTemplate,
            (record, error) -> new TopicPartition(
                NombresKafka.dltDe(record.topic()), record.partition()));
        recoverer.setFailIfSendResultIsError(true);
        recoverer.setWaitForSendResultTimeout(TIMEOUT_ENVIO_DLT);

        DefaultErrorHandler handler = new DefaultErrorHandler((record, error) -> {
            log.error("Mensaje Kafka no procesable; se publica en DLT topic={} particion={} offset={} key={}: {}",
                record.topic(), record.partition(), record.offset(), record.key(),
                error.getMessage());
            recoverer.accept(record, error);
        }, new FixedBackOff(1_000L, 2L));
        handler.addNotRetryableExceptions(
            EventoInvalidoException.class, DeserializationException.class);
        handler.setCommitRecovered(true);
        handler.setRetryListeners((record, error, intento) ->
            log.warn("Fallo Kafka intento {} topic={} particion={} offset={}: {}",
                intento, record.topic(), record.partition(),
                record.offset(), error.getMessage()));
        return handler;
    }
}
