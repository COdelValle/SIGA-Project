package cl.siga.msasistencias.mensajeria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import cl.siga.coreshare.dto.asistencia.AsistenciaResponseDTO;
import cl.siga.coreshare.dto.asistencia.enums.Justificacion;
import cl.siga.coreshare.dto.asistencia.enums.State;
import cl.siga.coreshare.dto.kafka.AccionEvento;
import cl.siga.coreshare.dto.kafka.EventoAsistenciaKafka;
import cl.siga.coreshare.mensajeria.NombresKafka;
import cl.siga.coreshare.mensajeria.kafka.KafkaEventOutbox;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PublicadorAsistenciaKafkaTest {

    @Test
    void registraSnapshotEnOutboxConLaClaveDelEstudiante() {
        KafkaEventOutbox outbox = mock(KafkaEventOutbox.class);
        PublicadorAsistenciaKafka publicador = new PublicadorAsistenciaKafka(outbox);

        publicador.publicar(new AsistenciaResponseDTO(
            2L, 10L, 4L, LocalDate.of(2026, 10, 7), State.AUSENTE,
            Justificacion.PENDIENTE, null), 60.0, 10L, 6L, AccionEvento.CREADA);

        ArgumentCaptor<EventoAsistenciaKafka> evento =
            ArgumentCaptor.forClass(EventoAsistenciaKafka.class);
        verify(outbox).registrar(any(), eq(NombresKafka.TOPIC_ASISTENCIAS), eq("10"), evento.capture());

        assertThat(evento.getValue().idAsistencia()).isEqualTo(2L);
        assertThat(evento.getValue().idEstudiante()).isEqualTo(10L);
        assertThat(evento.getValue().idCursoAsignatura()).isEqualTo(4L);
        assertThat(evento.getValue().porcentajeInasistencia()).isEqualTo(60.0);
        assertThat(evento.getValue().totalRegistros()).isEqualTo(10L);
        assertThat(evento.getValue().totalInasistencias()).isEqualTo(6L);
        assertThat(evento.getValue().accion()).isEqualTo(AccionEvento.CREADA);
    }

    @Test
    void registraEliminacionDelSnapshot() {
        KafkaEventOutbox outbox = mock(KafkaEventOutbox.class);
        PublicadorAsistenciaKafka publicador = new PublicadorAsistenciaKafka(outbox);

        publicador.publicarEliminada(10L, 4L, 2L);

        ArgumentCaptor<EventoAsistenciaKafka> evento =
            ArgumentCaptor.forClass(EventoAsistenciaKafka.class);
        verify(outbox).registrar(any(), eq(NombresKafka.TOPIC_ASISTENCIAS), eq("10"), evento.capture());

        assertThat(evento.getValue().accion()).isEqualTo(AccionEvento.ELIMINADA);
        assertThat(evento.getValue().idEstudiante()).isEqualTo(10L);
        assertThat(evento.getValue().idCursoAsignatura()).isEqualTo(4L);
        assertThat(evento.getValue().fecha()).isNull();
        assertThat(evento.getValue().porcentajeInasistencia()).isNull();
    }
}
