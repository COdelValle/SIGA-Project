package cl.siga.msnotas.service;

import java.util.List;
import java.util.Optional;

import cl.siga.msnotas.client.EvaluacionClient;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import cl.siga.coreshare.dto.evaluaciones.EvaluacionResponseDTO;
import cl.siga.coreshare.dto.kafka.AccionEvento;
import cl.siga.coreshare.dto.notas.ActualizarNotaRequestDTO;
import cl.siga.coreshare.dto.notas.NotaResponseDTO;
import cl.siga.coreshare.dto.notas.RegistrarNotaRequestDTO;
import cl.siga.coreshare.exception.BusinessException;
import cl.siga.coreshare.exception.ConflictException;
import cl.siga.coreshare.exception.ResourceNotFoundException;
import cl.siga.msnotas.client.EstudianteClient;
import cl.siga.msnotas.mensajeria.PublicadorNota;
import cl.siga.msnotas.mensajeria.PublicadorNotaKafka;
import cl.siga.msnotas.model.entity.Nota;
import cl.siga.msnotas.model.mapper.NotaMapper;
import cl.siga.msnotas.model.specifications.NotaSpecifications;
import cl.siga.msnotas.repository.NotaRepository;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Service
@Validated
@RequiredArgsConstructor
public class NotaService {
    private final NotaRepository repository;

    private final NotaMapper mapper;

    private final EstudianteClient estudianteClient;

    private final EvaluacionClient evaluacionClient;

    private final PublicadorNota publicador; // Productor RabbitMQ (misma lógica que las otras colas)
    private final PublicadorNotaKafka publicadorKafka;

    @Transactional (readOnly = true)
    public NotaResponseDTO getNotaById(Long id) {
        return mapper.toResponseDto(repository.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ResourceNotFoundException("Nota con ID " + id + " no encontrada.")));
    }

    @Transactional (readOnly = true)
    public Page<NotaResponseDTO> searchNotas(Long idEstudiante, Long idEvaluacion, Double lessThanScore, Double greaterThanScore, Pageable pageable) {
        Specification<Nota> spec = NotaSpecifications.isActive()
                .and(NotaSpecifications.hasIdEstudiante(idEstudiante))
                .and(NotaSpecifications.hasIdEvaluacion(idEvaluacion))
                .and(NotaSpecifications.hasScoreGreaterThanOrEqual(greaterThanScore))
                .and(NotaSpecifications.hasScoreLessThanOrEqual(lessThanScore));
        return repository.findAll(spec, pageable).map(mapper::toResponseDto);
    }

    @Transactional
    public NotaResponseDTO saveNota(@Valid RegistrarNotaRequestDTO request) {
        if (!estudianteClient.existsById(request.idEstudiante())) {
            throw new BusinessException("El estudiante con ID " + request.idEstudiante() + " no existe.");
        }
        if (!evaluacionClient.existsById(request.idEvaluacion())) {
            throw new BusinessException("La evaluación con ID " + request.idEvaluacion() + " no existe.");
        }

        Optional<Nota> existente = repository.findByIdEstudianteAndIdEvaluacion(
                request.idEstudiante(), request.idEvaluacion());
        if (existente.isPresent()) {
            Nota nota = existente.get();
            if (nota.isActive()) {
                throw new ConflictException("Ya existe una nota del estudiante " + request.idEstudiante()
                        + " en la evaluación " + request.idEvaluacion() + ".");
            }
            // Recreacion tras un delete logico: se reactiva la misma fila para
            // mantener la unicidad (id_estudiante, id_evaluacion). La fila ya
            // existía, así que se avisa como ACTUALIZADA.
            nota.setScore(request.score());
            nota.setActive(true);
            NotaResponseDTO reactivada = mapper.toResponseDto(repository.save(nota));
            publicador.publicarActualizada(reactivada);
            publicadorKafka.publicar(reactivada, AccionEvento.ACTUALIZADA);
            return reactivada;
        }

        Nota nota = mapper.toEntity(request);
        NotaResponseDTO creada = mapper.toResponseDto(repository.save(nota));
        publicador.publicarCreada(creada);
        publicadorKafka.publicar(creada, AccionEvento.CREADA);
        return creada;
    }

    @Transactional
    public NotaResponseDTO updateNota(Long id, @Valid ActualizarNotaRequestDTO request) {
        Nota existingNota = repository.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ResourceNotFoundException("Nota con ID " + id + " no encontrada."));

        mapper.updateEntityFromDto(request, existingNota);

        NotaResponseDTO actualizada = mapper.toResponseDto(repository.save(existingNota));
        publicador.publicarActualizada(actualizada);
        publicadorKafka.publicar(actualizada, AccionEvento.ACTUALIZADA);
        return actualizada;
    }

    @Transactional
    public void deleteNota(Long id) {
        Nota existingNota = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Nota con ID " + id + " no encontrada."));
        existingNota.setActive(false);
        repository.save(existingNota);
        publicadorKafka.publicarEliminada(
            existingNota.getId(),
            existingNota.getIdEstudiante(),
            existingNota.getIdEvaluacion(),
            idCursoAsignaturaDe(existingNota.getIdEvaluacion()));
    }

    private Long idCursoAsignaturaDe(Long idEvaluacion) {
        try {
            EvaluacionResponseDTO evaluacion = evaluacionClient.getEvaluacionById(idEvaluacion);
            return evaluacion == null ? null : evaluacion.idCursoAsignatura();
        } catch (RuntimeException error) {
            // La evaluación pudo eliminarse; el consumidor usará la proyección existente.
            return null;
        }
    }
}
