package cl.siga.msasistencias.mensajeria;

import cl.siga.coreshare.mensajeria.kafka.KafkaEventSender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/** Adapta el KafkaTemplate del servicio al contrato compartido del outbox. */
@Component
@RequiredArgsConstructor
public class KafkaEventSenderAdapter implements KafkaEventSender {

    private static final int TIMEOUT_SEGUNDOS = 10;

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public void enviar(String topic, String clave, String payload) {
        try {
            JsonNode evento = objectMapper.readTree(payload);
            kafkaTemplate.send(topic, clave, evento)
                .get(TIMEOUT_SEGUNDOS, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Envío Kafka interrumpido", error);
        } catch (Exception error) {
            throw new IllegalStateException(
                "No se pudo enviar el evento a Kafka: " + error.getMessage(), error);
        }
    }
}
