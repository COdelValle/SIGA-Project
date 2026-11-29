package cl.siga.coreshare.dto.kafka;

import cl.siga.coreshare.mensajeria.EventoTrazable;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

/**
 * Evento académico publicado en siga.academico.rendimiento.
 * La clave Kafka debe ser el id del estudiante para conservar el orden de sus
 * cambios de rendimiento.
 *
 * <p>En los eventos {@link AccionEvento#ELIMINADA} puntaje y promedio pueden
 * venir nulos: el consumidor borra la proyección de la evaluación y recalcula
 * las restantes del estudiante/curso.</p>
 */
public record EventoRendimientoKafka(
    @NotNull Long idNota,
    @NotNull Long idEstudiante,
    @NotNull Long idEvaluacion,
    Long idCursoAsignatura,
    Double puntaje,
    Double promedio,
    long evaluacionesInsuficientes,
    @NotNull LocalDateTime timestamp,
    @NotNull String idEvento,
    @NotNull String correlationId,
    AccionEvento accion
) implements EventoTrazable {

    /** Constructor compatible con eventos anteriores a la accion explicita. */
    public EventoRendimientoKafka(
            Long idNota,
            Long idEstudiante,
            Long idEvaluacion,
            Long idCursoAsignatura,
            Double puntaje,
            Double promedio,
            long evaluacionesInsuficientes,
            LocalDateTime timestamp,
            String idEvento,
            String correlationId) {
        this(idNota, idEstudiante, idEvaluacion, idCursoAsignatura, puntaje, promedio,
            evaluacionesInsuficientes, timestamp, idEvento, correlationId,
            AccionEvento.CREADA);
    }

    /** Los mensajes antiguos sin accion se comportan como upsert. */
    public AccionEvento accionEfectiva() {
        return accion == null ? AccionEvento.CREADA : accion;
    }
}
