package cl.siga.msasistencias.mensajeria;

import cl.siga.coreshare.dto.asistencia.AsistenciaResponseDTO;
import cl.siga.coreshare.dto.kafka.AccionEvento;
import cl.siga.coreshare.dto.kafka.EventoAsistenciaKafka;
import cl.siga.coreshare.mensajeria.NombresKafka;
import cl.siga.coreshare.mensajeria.kafka.KafkaEventOutbox;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * Registra snapshots de asistencia en el outbox de Kafka dentro de la
 * transacción de dominio. El dispatcher compartido los envía a ms-reportes.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PublicadorAsistenciaKafka {

    private final KafkaEventOutbox outbox;

    public void publicar(
            AsistenciaResponseDTO asistencia,
            double porcentajeInasistencia,
            long totalRegistros,
            long totalInasistencias,
            AccionEvento accion) {
        String idEvento = UUID.randomUUID().toString();
        EventoAsistenciaKafka evento = new EventoAsistenciaKafka(
            asistencia.id(),
            asistencia.idEstudiante(),
            asistencia.idCursoAsignatura(),
            asistencia.fecha(),
            asistencia.estado(),
            asistencia.justificacion(),
            porcentajeInasistencia,
            totalRegistros,
            totalInasistencias,
            LocalDateTime.now(),
            idEvento,
            correlationId(),
            accion);
        outbox.registrar(idEvento, NombresKafka.TOPIC_ASISTENCIAS,
            String.valueOf(asistencia.idEstudiante()), evento);
    }

    /**
     * La última asistencia del estudiante/curso fue eliminada y ya no quedan
     * registros activos: se retira el snapshot del reporte.
     */
    public void publicarEliminada(
            Long idEstudiante,
            Long idCursoAsignatura,
            Long idAsistencia) {
        String idEvento = UUID.randomUUID().toString();
        EventoAsistenciaKafka evento = new EventoAsistenciaKafka(
            idAsistencia,
            idEstudiante,
            idCursoAsignatura,
            null,
            null,
            null,
            null,
            0,
            0,
            LocalDateTime.now(),
            idEvento,
            correlationId(),
            AccionEvento.ELIMINADA);
        outbox.registrar(idEvento, NombresKafka.TOPIC_ASISTENCIAS,
            String.valueOf(idEstudiante), evento);
    }

    private String correlationId() {
        String value = MDC.get("correlationId");
        return value == null || value.isBlank() ? UUID.randomUUID().toString() : value;
    }
}
