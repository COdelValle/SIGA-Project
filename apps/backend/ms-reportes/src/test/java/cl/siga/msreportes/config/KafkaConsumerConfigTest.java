package cl.siga.msreportes.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cl.siga.coreshare.dto.asistencia.enums.State;
import cl.siga.coreshare.dto.kafka.EventoAsistenciaKafka;
import cl.siga.coreshare.mensajeria.EventoInvalidoException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties.AckMode;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.SendResult;

class KafkaConsumerConfigTest {

    private KafkaTemplate<String, Object> kafkaTemplate;
    private KafkaConsumerConfig config;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(any(ProducerRecord.class)))
            .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        config = new KafkaConsumerConfig("localhost:9092", 1, kafkaTemplate);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void publicaEnElTopicDltYConservaParticionYKey() {
        DefaultErrorHandler handler = config.errorHandler();
        ConsumerRecord<String, EventoAsistenciaKafka> record = new ConsumerRecord<>(
            "siga.academico.asistencias", 2, 42L, "10", evento());

        boolean manejado = handler.handleOne(
            new EventoInvalidoException("payload inválido"),
            record,
            mock(Consumer.class),
            mock(MessageListenerContainer.class));

        ArgumentCaptor<ProducerRecord> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(captor.capture());
        ProducerRecord enviado = captor.getValue();
        assertThat(manejado).isTrue();
        assertThat(enviado.topic()).isEqualTo("siga.academico.asistencias.DLT");
        assertThat(enviado.partition()).isEqualTo(2);
        assertThat(enviado.key()).isEqualTo("10");
        assertThat(enviado.headers().lastHeader("kafka_dlt-exception-fqcn")).isNotNull();
    }

    @Test
    void configurarElContenedorConCommitPorRegistro() {
        assertThat(config.asistenciaKafkaListenerContainerFactory()
            .getContainerProperties()
            .getAckMode())
            .isEqualTo(AckMode.RECORD);
    }

    private EventoAsistenciaKafka evento() {
        return new EventoAsistenciaKafka(
            1L, 10L, 20L, LocalDate.now(), State.AUSENTE, null,
            30.0, 10, 3, LocalDateTime.now(), "evento-a", "corr-a");
    }
}
