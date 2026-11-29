package cl.siga.msnotas.mensajeria;

import cl.siga.coreshare.dto.evaluaciones.EvaluacionResponseDTO;
import cl.siga.coreshare.dto.kafka.AccionEvento;
import cl.siga.coreshare.dto.kafka.EventoRendimientoKafka;
import cl.siga.coreshare.dto.notas.NotaResponseDTO;
import cl.siga.coreshare.mensajeria.NombresKafka;
import cl.siga.coreshare.mensajeria.kafka.KafkaEventOutbox;
import cl.siga.msnotas.client.EvaluacionClient;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * Registra cambios de notas en el outbox de Kafka dentro de la transacción de
 * dominio. El dispatcher compartido los envía a ms-reportes con reintentos.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PublicadorNotaKafka {

    private final KafkaEventOutbox outbox;
    private final EvaluacionClient evaluacionClient;

    public void publicar(NotaResponseDTO nota, AccionEvento accion) {
        String idEvento = UUID.randomUUID().toString();
        String correlationId = correlationId();
        Long idCursoAsignatura = idCursoAsignatura(nota);
        EventoRendimientoKafka evento = new EventoRendimientoKafka(
            nota.id(),
            nota.idEstudiante(),
            nota.idEvaluacion(),
            idCursoAsignatura,
            nota.score(),
            null,
            0,
            LocalDateTime.now(),
            idEvento,
            correlationId,
            accion);
        outbox.registrar(idEvento, NombresKafka.TOPIC_RENDIMIENTO,
            String.valueOf(nota.idEstudiante()), evento);
    }

    /**
     * Notifica la eliminación lógica de una nota. El idCursoAsignatura puede
     * venir nulo si la evaluación ya no está activa; el consumidor usará la
     * proyección existente para recalcular el curso.
     */
    public void publicarEliminada(
            Long idNota,
            Long idEstudiante,
            Long idEvaluacion,
            Long idCursoAsignatura) {
        String idEvento = UUID.randomUUID().toString();
        EventoRendimientoKafka evento = new EventoRendimientoKafka(
            idNota,
            idEstudiante,
            idEvaluacion,
            idCursoAsignatura,
            null,
            null,
            0,
            LocalDateTime.now(),
            idEvento,
            correlationId(),
            AccionEvento.ELIMINADA);
        outbox.registrar(idEvento, NombresKafka.TOPIC_RENDIMIENTO,
            String.valueOf(idEstudiante), evento);
    }

    private Long idCursoAsignatura(NotaResponseDTO nota) {
        try {
            EvaluacionResponseDTO evaluacion = evaluacionClient.getEvaluacionById(nota.idEvaluacion());
            return evaluacion == null ? null : evaluacion.idCursoAsignatura();
        } catch (RuntimeException error) {
            log.warn("No se pudo enriquecer nota {} con idCursoAsignatura: {}",
                nota.id(), error.getMessage());
            return null;
        }
    }

    private String correlationId() {
        String value = MDC.get("correlationId");
        return value == null || value.isBlank() ? UUID.randomUUID().toString() : value;
    }
}
