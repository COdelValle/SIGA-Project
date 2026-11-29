package cl.siga.coreshare.mensajeria.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persiste un evento de Kafka en la misma transacción que el cambio de dominio.
 * El dispatcher lo envía después del commit y reintenta si Kafka no responde.
 */
@RequiredArgsConstructor
public class KafkaEventOutbox {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(String idEvento, String topic, String clave, Object evento) {
        if (idEvento == null || idEvento.isBlank()) {
            throw new IllegalArgumentException("El evento de Kafka debe tener idEvento.");
        }
        final String payload;
        try {
            payload = objectMapper.writeValueAsString(evento);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("No se pudo serializar el evento de Kafka.", error);
        }
        LocalDateTime ahora = LocalDateTime.now();

        jdbcTemplate.update("""
            INSERT INTO kafka_event_outbox
                (id_evento, topic, clave, payload, estado,
                 intentos, proximo_intento, creado_en)
            VALUES (?, ?, ?, ?, 'PENDIENTE', 0, ?, ?)
            """,
            idEvento,
            topic,
            clave,
            payload,
            ahora,
            ahora);
    }
}
