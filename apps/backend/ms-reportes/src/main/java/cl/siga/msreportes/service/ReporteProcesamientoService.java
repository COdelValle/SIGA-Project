package cl.siga.msreportes.service;

import cl.siga.coreshare.dto.kafka.AccionEvento;
import cl.siga.coreshare.dto.kafka.EventoAsistenciaKafka;
import cl.siga.coreshare.dto.kafka.EventoRendimientoKafka;
import cl.siga.coreshare.dto.notificaciones.NivelRiesgo;
import cl.siga.coreshare.dto.notificaciones.TipoRiesgo;
import cl.siga.coreshare.mensajeria.EventoInvalidoException;
import cl.siga.msreportes.model.entity.*;
import cl.siga.msreportes.repository.*;
import cl.siga.msreportes.mensajeria.PublicadorAlertaRiesgo;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
public class ReporteProcesamientoService {

    private final Validator validator;
    private final EventoReporteProcesadoRepository eventosRepository;
    private final ProyeccionAsistenciaRepository asistenciaRepository;
    private final ProyeccionRendimientoRepository rendimientoRepository;
    private final AlertaRiesgoRepository alertasRepository;
    private final PublicadorAlertaRiesgo publicadorAlerta;

    @Autowired
    public ReporteProcesamientoService(
            Validator validator,
            EventoReporteProcesadoRepository eventosRepository,
            ProyeccionAsistenciaRepository asistenciaRepository,
            ProyeccionRendimientoRepository rendimientoRepository,
            AlertaRiesgoRepository alertasRepository,
            PublicadorAlertaRiesgo publicadorAlerta) {
        this.validator = validator;
        this.eventosRepository = eventosRepository;
        this.asistenciaRepository = asistenciaRepository;
        this.rendimientoRepository = rendimientoRepository;
        this.alertasRepository = alertasRepository;
        this.publicadorAlerta = publicadorAlerta;
    }

    public ReporteProcesamientoService(
            Validator validator,
            EventoReporteProcesadoRepository eventosRepository,
            ProyeccionAsistenciaRepository asistenciaRepository,
            ProyeccionRendimientoRepository rendimientoRepository,
            AlertaRiesgoRepository alertasRepository) {
        this(validator, eventosRepository, asistenciaRepository, rendimientoRepository,
            alertasRepository, null);
    }

    @Transactional
    public void procesarAsistencia(ConsumerRecord<String, EventoAsistenciaKafka> record) {
        EventoAsistenciaKafka evento = validar(record.value());
        if (eventosRepository.existsByIdEvento(evento.idEvento())) {
            log.info("Evento de asistencia duplicado ignorado idEvento={} correlationId={}",
                evento.idEvento(), evento.correlationId());
            return;
        }

        if (evento.accionEfectiva() == AccionEvento.ELIMINADA) {
            asistenciaRepository.findByIdEstudianteAndIdCursoAsignatura(
                    evento.idEstudiante(), evento.idCursoAsignatura())
                .ifPresent(asistenciaRepository::delete);
            registrarProcesado(record, evento.idEvento(), evento.timestamp(), evento.correlationId());
            return;
        }

        if (evento.fecha() == null || evento.estado() == null
                || evento.porcentajeInasistencia() == null) {
            throw new EventoInvalidoException(
                "Payload Kafka inválido: fecha, estado y porcentajeInasistencia son obligatorios.");
        }

        ProyeccionAsistencia proyeccion = asistenciaRepository
            .findByIdEstudianteAndIdCursoAsignatura(
                evento.idEstudiante(), evento.idCursoAsignatura())
            .orElseGet(ProyeccionAsistencia::new);
        NivelRiesgo nivelAnterior = proyeccion.getNivelRiesgo();
        double porcentajeAnterior = proyeccion.getPorcentajeInasistencia();
        NivelRiesgo nivelNuevo = nivelAsistencia(evento.porcentajeInasistencia());
        proyeccion.setIdEstudiante(evento.idEstudiante());
        proyeccion.setIdCursoAsignatura(evento.idCursoAsignatura());
        proyeccion.setIdAsistencia(evento.idAsistencia());
        proyeccion.setFecha(evento.fecha());
        proyeccion.setEstado(evento.estado());
        proyeccion.setPorcentajeInasistencia(evento.porcentajeInasistencia());
        proyeccion.setTotalRegistros(evento.totalRegistros());
        proyeccion.setTotalInasistencias(evento.totalInasistencias());
        proyeccion.setNivelRiesgo(nivelNuevo);
        proyeccion.setIdEvento(evento.idEvento());
        proyeccion.setCorrelationId(evento.correlationId());
        proyeccion.setActualizadoEn(evento.timestamp());
        asistenciaRepository.save(proyeccion);
        registrarAlertaAsistencia(evento, nivelAnterior, nivelNuevo, porcentajeAnterior);
        registrarCambioEstado(evento.idEvento(), evento.correlationId(), evento.idEstudiante(),
            evento.idCursoAsignatura(), nivelAnterior, nivelNuevo, "asistencia");
        registrarProcesado(record, evento.idEvento(), evento.timestamp(), evento.correlationId());
    }

    @Transactional
    public void procesarRendimiento(ConsumerRecord<String, EventoRendimientoKafka> record) {
        EventoRendimientoKafka evento = validar(record.value());
        if (eventosRepository.existsByIdEvento(evento.idEvento())) {
            log.info("Evento de rendimiento duplicado ignorado idEvento={} correlationId={}",
                evento.idEvento(), evento.correlationId());
            return;
        }

        if (evento.accionEfectiva() == AccionEvento.ELIMINADA) {
            ProyeccionRendimiento existente = rendimientoRepository
                .findByIdEstudianteAndIdEvaluacion(evento.idEstudiante(), evento.idEvaluacion())
                .orElse(null);
            if (existente != null) {
                Long idCurso = evento.idCursoAsignatura() != null
                    ? evento.idCursoAsignatura()
                    : existente.getIdCursoAsignatura();
                rendimientoRepository.delete(existente);
                recalcularRendimientoDelCurso(evento.idEstudiante(), idCurso, null);
            }
            registrarProcesado(record, evento.idEvento(), evento.timestamp(), evento.correlationId());
            return;
        }

        ProyeccionRendimiento proyeccion = rendimientoRepository
            .findByIdEstudianteAndIdEvaluacion(evento.idEstudiante(), evento.idEvaluacion())
            .orElseGet(ProyeccionRendimiento::new);
        NivelRiesgo nivelAnterior = proyeccion.getNivelRiesgo();
        Long idCurso = evento.idCursoAsignatura() != null
            ? evento.idCursoAsignatura()
            : proyeccion.getIdCursoAsignatura();
        proyeccion.setIdEstudiante(evento.idEstudiante());
        proyeccion.setIdEvaluacion(evento.idEvaluacion());
        proyeccion.setIdCursoAsignatura(idCurso);
        proyeccion.setIdNota(evento.idNota());
        proyeccion.setPuntaje(evento.puntaje());
        proyeccion.setNivelRiesgo(nivelRendimiento(
            evento.promedio(), evento.puntaje(), evento.evaluacionesInsuficientes()));
        proyeccion.setIdEvento(evento.idEvento());
        proyeccion.setCorrelationId(evento.correlationId());
        proyeccion.setActualizadoEn(evento.timestamp());
        rendimientoRepository.save(proyeccion);

        IndicadoresRendimiento indicadores = recalcularRendimientoDelCurso(
            evento.idEstudiante(), idCurso, proyeccion);
        NivelRiesgo nivelNuevo = nivelRendimiento(indicadores.promedio(), null,
            indicadores.evaluacionesInsuficientes());
        EventoRendimientoKafka eventoCalculado = new EventoRendimientoKafka(
            evento.idNota(), evento.idEstudiante(), evento.idEvaluacion(),
            idCurso, evento.puntaje(), indicadores.promedio(),
            indicadores.evaluacionesInsuficientes(), evento.timestamp(),
            evento.idEvento(), evento.correlationId(), evento.accionEfectiva());
        registrarAlertaRendimiento(eventoCalculado, nivelAnterior, nivelNuevo);
        registrarCambioEstado(evento.idEvento(), evento.correlationId(), evento.idEstudiante(),
            idCurso, nivelAnterior, nivelNuevo, "rendimiento");
        registrarProcesado(record, evento.idEvento(), evento.timestamp(), evento.correlationId());
    }

    /**
     * Recalcula el promedio simple y las evaluaciones insuficientes del
     * estudiante/curso y los replica en todas las proyecciones del curso.
     * Devuelve los indicadores finales para alertas/cambios de estado.
     */
    private IndicadoresRendimiento recalcularRendimientoDelCurso(
            Long idEstudiante,
            Long idCursoAsignatura,
            ProyeccionRendimiento proyeccionActual) {
        if (idEstudiante == null || idCursoAsignatura == null) {
            return new IndicadoresRendimiento(null, 0);
        }
        List<ProyeccionRendimiento> proyecciones = new ArrayList<>(
            rendimientoRepository.findByIdEstudianteAndIdCursoAsignatura(
                idEstudiante, idCursoAsignatura));
        if (proyeccionActual != null && proyecciones.stream().noneMatch(proyeccion ->
                Objects.equals(proyeccion.getIdEstudiante(), proyeccionActual.getIdEstudiante())
                    && Objects.equals(proyeccion.getIdEvaluacion(), proyeccionActual.getIdEvaluacion()))) {
            proyecciones.add(proyeccionActual);
        }
        double suma = 0.0;
        long cantidad = 0;
        long insuficientes = 0;
        for (ProyeccionRendimiento proyeccion : proyecciones) {
            if (proyeccion.getPuntaje() != null) {
                suma += proyeccion.getPuntaje();
                cantidad++;
                if (proyeccion.getPuntaje() < 4.0) {
                    insuficientes++;
                }
            }
        }
        Double promedio = cantidad == 0 ? null : suma / cantidad;
        NivelRiesgo nivel = nivelRendimiento(promedio, null, insuficientes);
        for (ProyeccionRendimiento proyeccion : proyecciones) {
            proyeccion.setPromedio(promedio);
            proyeccion.setEvaluacionesInsuficientes(insuficientes);
            proyeccion.setNivelRiesgo(nivel);
            rendimientoRepository.save(proyeccion);
        }
        return new IndicadoresRendimiento(promedio, insuficientes);
    }

    private record IndicadoresRendimiento(Double promedio, long evaluacionesInsuficientes) {
    }

    private <T> T validar(T evento) {
        if (evento == null) {
            throw new EventoInvalidoException("El payload Kafka no puede ser nulo.");
        }
        var errores = validator.validate(evento);
        if (!errores.isEmpty()) {
            String detalle = errores.stream()
                .map(ConstraintViolation::getPropertyPath)
                .map(Object::toString)
                .sorted()
                .reduce((a, b) -> a + ", " + b)
                .orElse("payload inválido");
            throw new EventoInvalidoException("Payload Kafka inválido: " + detalle);
        }
        return evento;
    }

    private void registrarProcesado(
            ConsumerRecord<?, ?> record,
            String idEvento,
            LocalDateTime timestamp,
            String correlationId) {
        try {
            eventosRepository.save(EventoReporteProcesado.builder()
                .idEvento(idEvento)
                .topic(record.topic())
                .particion(record.partition())
                .offsetKafka(record.offset())
                .correlationId(correlationId)
                .timestampEvento(timestamp)
                .procesadoEn(LocalDateTime.now())
                .build());
        } catch (DataIntegrityViolationException error) {
            throw new IllegalStateException(
                "El evento ya fue registrado concurrentemente: " + idEvento, error);
        }
    }

    private NivelRiesgo nivelAsistencia(double porcentaje) {
        if (porcentaje > 40.0) {
            return NivelRiesgo.CRITICO;
        }
        if (porcentaje > 20.0) {
            return NivelRiesgo.PREVENTIVO;
        }
        return NivelRiesgo.NORMAL;
    }

    private NivelRiesgo nivelRendimiento(
            Double promedio, Double puntaje, long evaluacionesInsuficientes) {
        Double indicador = promedio == null ? puntaje : promedio;
        if (evaluacionesInsuficientes >= 2
                || indicador != null && indicador < 4.0) {
            return NivelRiesgo.CRITICO;
        }
        if (indicador != null && indicador < 5.0) {
            return NivelRiesgo.PREVENTIVO;
        }
        return NivelRiesgo.NORMAL;
    }

    private void registrarAlertaAsistencia(
            EventoAsistenciaKafka evento,
            NivelRiesgo nivelAnterior,
            NivelRiesgo nivelNuevo,
            double porcentajeAnterior) {
        int umbral = umbralCruzado(porcentajeAnterior, evento.porcentajeInasistencia());
        boolean cambioEstado = nivelNuevo != nivelAnterior
            && nivelNuevo != NivelRiesgo.NORMAL;
        if (umbral == 0 && !cambioEstado) {
            return;
        }
        String clave = "ASISTENCIA|" + evento.idEvento() + "|" + umbral + "|" + nivelNuevo;
        registrarAlerta(AlertaRiesgo.builder()
            .claveIdempotencia(clave)
            .tipoRiesgo(TipoRiesgo.INASISTENCIA)
            .idEstudiante(evento.idEstudiante())
            .idCursoAsignatura(evento.idCursoAsignatura())
            .nivelAnterior(nivelAnterior)
            .nivelNuevo(nivelNuevo)
            .porcentajeInasistencia(evento.porcentajeInasistencia())
            .motivo(motivoAsistencia(evento.porcentajeInasistencia(), umbral))
            .idEvento(evento.idEvento())
            .correlationId(evento.correlationId())
            .creadaEn(LocalDateTime.now())
            .build());
    }

    private void registrarAlertaRendimiento(
            EventoRendimientoKafka evento,
            NivelRiesgo nivelAnterior,
            NivelRiesgo nivelNuevo) {
        if (nivelNuevo == NivelRiesgo.NORMAL
                || nivelNuevo == nivelAnterior && nivelAnterior != null) {
            return;
        }
        Double indicador = evento.promedio() == null ? evento.puntaje() : evento.promedio();
        String motivo = evento.evaluacionesInsuficientes() >= 2
            ? "El estudiante acumula dos o más evaluaciones insuficientes."
            : "El indicador de rendimiento es inferior al mínimo establecido: " + indicador + ".";
        registrarAlerta(AlertaRiesgo.builder()
            .claveIdempotencia("RENDIMIENTO|" + evento.idEvento() + "|" + nivelNuevo)
            .tipoRiesgo(TipoRiesgo.BAJO_RENDIMIENTO)
            .idEstudiante(evento.idEstudiante())
            .idCursoAsignatura(evento.idCursoAsignatura())
            .nivelAnterior(nivelAnterior)
            .nivelNuevo(nivelNuevo)
            .promedio(evento.promedio() == null ? evento.puntaje() : evento.promedio())
            .evaluacionesInsuficientes(evento.evaluacionesInsuficientes())
            .motivo(motivo)
            .idEvento(evento.idEvento())
            .correlationId(evento.correlationId())
            .creadaEn(LocalDateTime.now())
            .build());
    }

    private void registrarCambioEstado(
            String idEvento,
            String correlationId,
            Long idEstudiante,
            Long idCursoAsignatura,
            NivelRiesgo nivelAnterior,
            NivelRiesgo nivelNuevo,
            String dominio) {
        if (nivelAnterior == null || nivelAnterior == nivelNuevo) {
            return;
        }
        registrarAlerta(AlertaRiesgo.builder()
            .claveIdempotencia("ESTADO|" + dominio + "|" + idEvento + "|" + nivelNuevo)
            .tipoRiesgo(TipoRiesgo.CAMBIO_ESTADO_ACADEMICO)
            .idEstudiante(idEstudiante)
            .idCursoAsignatura(idCursoAsignatura)
            .nivelAnterior(nivelAnterior)
            .nivelNuevo(nivelNuevo)
            .motivo("El estado académico cambió de " + nivelAnterior + " a " + nivelNuevo + ".")
            .idEvento(idEvento)
            .correlationId(correlationId)
            .creadaEn(LocalDateTime.now())
            .build());
    }

    private void registrarAlerta(AlertaRiesgo alerta) {
        if (alertasRepository.existsByClaveIdempotencia(alerta.getClaveIdempotencia())) {
            log.info("Alerta duplicada ignorada claveIdempotencia={}", alerta.getClaveIdempotencia());
            return;
        }
        try {
            alertasRepository.save(alerta);
            if (publicadorAlerta != null) {
                publicadorAlerta.publicar(alerta);
            }
        } catch (DataIntegrityViolationException error) {
            log.info("Alerta concurrente ignorada claveIdempotencia={}", alerta.getClaveIdempotencia());
        }
    }

    private int umbralCruzado(double anterior, double actual) {
        if (anterior == 0.0 && actual > 60.0) {
            return 60;
        }
        if (anterior == 0.0 && actual > 40.0) {
            return 40;
        }
        if (anterior == 0.0 && actual > 20.0) {
            return 20;
        }
        if (anterior <= 60.0 && actual > 60.0) {
            return 60;
        }
        if (anterior <= 40.0 && actual > 40.0) {
            return 40;
        }
        if (anterior <= 20.0 && actual > 20.0) {
            return 20;
        }
        return 0;
    }

    private String motivoAsistencia(double porcentaje, int umbral) {
        if (umbral > 0) {
            return "La inasistencia superó el umbral del " + umbral + "% (" + porcentaje + "%).";
        }
        return "El nivel de riesgo de inasistencia cambió a preventivo o crítico.";
    }
}
