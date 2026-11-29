package cl.siga.coreshare.dto.kafka;

import cl.siga.coreshare.dto.asistencia.enums.Justificacion;
import cl.siga.coreshare.dto.asistencia.enums.State;
import cl.siga.coreshare.mensajeria.EventoTrazable;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Evento académico publicado en siga.academico.asistencias.
 * La clave Kafka debe ser el id del estudiante para conservar el orden de sus
 * registros dentro de una partición.
 *
 * <p>En los eventos {@link AccionEvento#ELIMINADA} los campos de la asistencia
 * pueden venir nulos: basta con idEstudiante e idCursoAsignatura para retirar la
 * proyección, ya que el reporte guarda un snapshot por estudiante/curso.</p>
 */
public record EventoAsistenciaKafka(
    Long idAsistencia,
    @NotNull Long idEstudiante,
    @NotNull Long idCursoAsignatura,
    LocalDate fecha,
    State estado,
    Justificacion justificacion,
    Double porcentajeInasistencia,
    long totalRegistros,
    long totalInasistencias,
    @NotNull LocalDateTime timestamp,
    @NotNull String idEvento,
    @NotNull String correlationId,
    AccionEvento accion
) implements EventoTrazable {

    /** Constructor compatible con eventos anteriores a la accion explicita. */
    public EventoAsistenciaKafka(
            Long idAsistencia,
            Long idEstudiante,
            Long idCursoAsignatura,
            LocalDate fecha,
            State estado,
            Justificacion justificacion,
            double porcentajeInasistencia,
            long totalRegistros,
            long totalInasistencias,
            LocalDateTime timestamp,
            String idEvento,
            String correlationId) {
        this(idAsistencia, idEstudiante, idCursoAsignatura, fecha, estado, justificacion,
            porcentajeInasistencia, totalRegistros, totalInasistencias, timestamp, idEvento,
            correlationId, AccionEvento.CREADA);
    }

    /** Los mensajes antiguos sin accion se comportan como upsert. */
    public AccionEvento accionEfectiva() {
        return accion == null ? AccionEvento.CREADA : accion;
    }
}
