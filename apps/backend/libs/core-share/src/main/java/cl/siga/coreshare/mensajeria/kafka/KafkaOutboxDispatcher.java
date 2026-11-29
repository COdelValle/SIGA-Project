package cl.siga.coreshare.mensajeria.kafka;

import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

/**
 * Envía a Kafka los eventos pendientes de {@code kafka_event_outbox}.
 * Los bloqueos de fila evitan que dos instancias envíen la misma fila a la vez;
 * el idEvento permite al consumidor deduplicar una entrega repetida.
 */
@RequiredArgsConstructor
@Slf4j
public class KafkaOutboxDispatcher {

    private static final int LOTE = 20;
    private static final int MAX_INTENTOS = 8;

    private final JdbcTemplate jdbcTemplate;
    private final KafkaEventSender sender;

    @Scheduled(fixedDelayString = "${siga.kafka.outbox.delay-ms:1000}")
    @Transactional
    public void publicarPendientes() {
        List<OutboxRow> pendientes = jdbcTemplate.query("""
            SELECT id_evento, topic, clave, payload, intentos
            FROM kafka_event_outbox
            WHERE estado = 'PENDIENTE' AND proximo_intento <= CURRENT_TIMESTAMP(6)
            ORDER BY creado_en
            LIMIT 20
            FOR UPDATE SKIP LOCKED
            """, (rs, rowNum) -> new OutboxRow(
                rs.getString("id_evento"),
                rs.getString("topic"),
                rs.getString("clave"),
                rs.getString("payload"),
                rs.getInt("intentos")));

        for (OutboxRow row : pendientes) {
            despachar(row);
        }
    }

    private void despachar(OutboxRow row) {
        try {
            sender.enviar(row.topic(), row.clave(), row.payload());
            jdbcTemplate.update("""
                UPDATE kafka_event_outbox
                SET estado = 'ENVIADO', enviado_en = CURRENT_TIMESTAMP(6), ultimo_error = NULL
                WHERE id_evento = ?
                """, row.idEvento());
            log.info("Evento Kafka enviado topic={} idEvento={}", row.topic(), row.idEvento());
        } catch (Exception error) {
            registrarFallo(row, error);
        }
    }

    private void registrarFallo(OutboxRow row, Exception error) {
        int intentos = row.intentos() + 1;
        boolean agotado = intentos >= MAX_INTENTOS;
        int esperaSegundos = Math.min(1 << Math.min(intentos, 8), 300);
        LocalDateTime proximoIntento = agotado
            ? LocalDateTime.now()
            : LocalDateTime.now().plusSeconds(esperaSegundos);
        String estado = agotado ? "FALLIDO" : "PENDIENTE";
        String detalle = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        if (detalle.length() > 1000) {
            detalle = detalle.substring(0, 1000);
        }
        jdbcTemplate.update("""
            UPDATE kafka_event_outbox
            SET estado = ?, intentos = ?, proximo_intento = ?, ultimo_error = ?
            WHERE id_evento = ?
            """, estado, intentos, proximoIntento, detalle, row.idEvento());
        log.warn("Fallo al enviar evento Kafka idEvento={} intento={} estado={}",
            row.idEvento(), intentos, estado);
    }

    private record OutboxRow(
        String idEvento,
        String topic,
        String clave,
        String payload,
        int intentos) {
    }
}
