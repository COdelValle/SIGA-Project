package cl.siga.bffweb.domain.reportes;

import cl.siga.bffweb.domain.docentes.DocenteContextService;
import cl.siga.bffweb.integration.apoderados.ApoderadoClient;
import cl.siga.bffweb.integration.estudiantes.EstudianteClient;
import cl.siga.bffweb.integration.evaluaciones.EvaluacionClient;
import cl.siga.bffweb.integration.reportes.ReporteClient;
import cl.siga.coreshare.dto.apoderado.ApoderadoResponseDTO;
import cl.siga.coreshare.dto.common.PageResponseDTO;
import cl.siga.coreshare.dto.estudiante.EstudianteResponseDTO;
import cl.siga.coreshare.dto.evaluaciones.EvaluacionResponseDTO;
import cl.siga.coreshare.dto.reportes.IndicadorAsistenciaDTO;
import cl.siga.coreshare.dto.reportes.IndicadorRendimientoDTO;
import cl.siga.coreshare.exception.BusinessException;
import cl.siga.coreshare.security.SecurityUtils;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class ReporteBffService {

    private static final int PAGE_SIZE = 500;

    private final ReporteClient reporteClient;
    private final EstudianteClient estudianteClient;
    private final ApoderadoClient apoderadoClient;
    private final DocenteContextService docenteContext;
    private final EvaluacionClient evaluacionClient;

    public List<IndicadorAsistenciaDTO> buscarAsistencia(
            Long estudiante, Long curso, LocalDate from, LocalDate to) {
        Long idEstudiante = resolverEstudiante(estudiante, curso);
        validarCurso(curso);
        return reporteClient.buscarAsistencia(idEstudiante, curso, from, to);
    }

    public List<IndicadorRendimientoDTO> buscarRendimiento(
            Long estudiante, Long curso, LocalDate from, LocalDate to) {
        Long idEstudiante = resolverEstudiante(estudiante, curso);
        validarCurso(curso);
        return conNombreEvaluacion(
            reporteClient.buscarRendimiento(idEstudiante, curso, from, to));
    }

    /**
     * La proyeccion de ms-reportes solo conserva el id de la evaluacion. El
     * nombre se resuelve aqui para que la UI no tenga que mostrar ids internos.
     * Si ms-evaluaciones no responde, el indicador queda con nombre nulo y el
     * reporte sigue disponible.
     */
    private List<IndicadorRendimientoDTO> conNombreEvaluacion(
            List<IndicadorRendimientoDTO> indicadores) {
        if (indicadores == null || indicadores.isEmpty()) {
            return List.of();
        }
        Map<Long, String> nombres = new HashMap<>();
        indicadores.stream()
            .map(IndicadorRendimientoDTO::idCursoAsignatura)
            .filter(Objects::nonNull)
            .distinct()
            .forEach(idCurso -> cargarNombresEvaluaciones(idCurso, nombres));
        return indicadores.stream()
            .map(indicador -> new IndicadorRendimientoDTO(
                indicador.idEstudiante(),
                indicador.idEvaluacion(),
                indicador.idCursoAsignatura(),
                indicador.puntaje(),
                indicador.promedio(),
                indicador.evaluacionesInsuficientes(),
                indicador.nivelRiesgo(),
                indicador.actualizadoEn(),
                nombres.get(indicador.idEvaluacion())))
            .toList();
    }

    private void cargarNombresEvaluaciones(Long idCursoAsignatura, Map<Long, String> nombres) {
        try {
            PageResponseDTO<EvaluacionResponseDTO> pagina =
                evaluacionClient.searchEvaluacionesByAsignatura(idCursoAsignatura, PAGE_SIZE);
            if (pagina != null && pagina.content() != null) {
                pagina.content().forEach(
                    evaluacion -> nombres.putIfAbsent(evaluacion.id(), evaluacion.nombre()));
            }
        } catch (RuntimeException error) {
            log.warn("No se pudieron obtener los nombres de evaluaciones del curso {}: {}",
                idCursoAsignatura, error.getMessage());
        }
    }

    private Long resolverEstudiante(Long solicitado, Long curso) {
        if (SecurityUtils.isAdmin()) {
            return solicitado;
        }
        if (SecurityUtils.hasRole("DOCENTE")) {
            if (curso == null) {
                throw new AccessDeniedException("Un docente debe filtrar por curso.");
            }
            return solicitado;
        }
        if (solicitado == null) {
            if (!SecurityUtils.hasRole("ESTUDIANTE")) {
                throw new AccessDeniedException("Debes indicar un estudiante.");
            }
            EstudianteResponseDTO propio = estudianteClient.getEstudianteByIdUsuario(oid());
            return propio.id();
        }
        EstudianteResponseDTO estudiante = estudianteClient.getEstudianteById(solicitado);
        if (SecurityUtils.hasRole("ESTUDIANTE") && oid().equals(estudiante.idUsuario())) {
            return solicitado;
        }
        if (SecurityUtils.hasRole("APODERADO")) {
            ApoderadoResponseDTO apoderado = apoderadoClient.getApoderadoByIdUsuario(oid());
            boolean vinculado = apoderado.estudiantes() != null
                && apoderado.estudiantes().stream()
                    .anyMatch(vinculo -> solicitado.equals(vinculo.idEstudiante()));
            if (vinculado) {
                return solicitado;
            }
        }
        throw new AccessDeniedException("No tienes permiso para consultar este estudiante.");
    }

    private void validarCurso(Long curso) {
        if (curso != null && SecurityUtils.hasRole("DOCENTE")) {
            docenteContext.validarCursoDelDocente(curso);
        }
    }

    private String oid() {
        return SecurityUtils.getCurrentUserOid()
            .orElseThrow(() -> new BusinessException("No se pudo determinar el usuario autenticado."));
    }
}
