package cl.siga.msnotas.mensajeria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cl.siga.coreshare.dto.evaluaciones.EvaluacionResponseDTO;
import cl.siga.coreshare.dto.evaluaciones.enums.TipoEvaluacion;
import cl.siga.coreshare.dto.kafka.AccionEvento;
import cl.siga.coreshare.dto.kafka.EventoRendimientoKafka;
import cl.siga.coreshare.dto.notas.NotaResponseDTO;
import cl.siga.coreshare.mensajeria.NombresKafka;
import cl.siga.coreshare.mensajeria.kafka.KafkaEventOutbox;
import cl.siga.msnotas.client.EvaluacionClient;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PublicadorNotaKafkaTest {

    @Test
    void registraEventoEnOutboxConLaClaveDelEstudiante() {
        KafkaEventOutbox outbox = mock(KafkaEventOutbox.class);
        EvaluacionClient evaluacionClient = mock(EvaluacionClient.class);
        when(evaluacionClient.getEvaluacionById(12L))
            .thenReturn(new EvaluacionResponseDTO(12L, "PRUEBA", TipoEvaluacion.SUMATIVA, 30.0, 8L, true));
        PublicadorNotaKafka publicador = new PublicadorNotaKafka(outbox, evaluacionClient);

        publicador.publicar(new NotaResponseDTO(4L, 10L, 12L, 6.0), AccionEvento.CREADA);

        ArgumentCaptor<String> idEvento = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> topic = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> clave = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<EventoRendimientoKafka> evento =
            ArgumentCaptor.forClass(EventoRendimientoKafka.class);
        verify(outbox).registrar(idEvento.capture(), topic.capture(), clave.capture(), evento.capture());

        assertThat(idEvento.getValue()).isNotBlank();
        assertThat(topic.getValue()).isEqualTo(NombresKafka.TOPIC_RENDIMIENTO);
        assertThat(clave.getValue()).isEqualTo("10");
        assertThat(evento.getValue().idNota()).isEqualTo(4L);
        assertThat(evento.getValue().idEstudiante()).isEqualTo(10L);
        assertThat(evento.getValue().idEvaluacion()).isEqualTo(12L);
        assertThat(evento.getValue().idCursoAsignatura()).isEqualTo(8L);
        assertThat(evento.getValue().puntaje()).isEqualTo(6.0);
        assertThat(evento.getValue().accion()).isEqualTo(AccionEvento.CREADA);
        assertThat(evento.getValue().idEvento()).isNotBlank();
        assertThat(evento.getValue().correlationId()).isNotBlank();
    }

    @Test
    void registraEventoEliminadoSinPuntaje() {
        KafkaEventOutbox outbox = mock(KafkaEventOutbox.class);
        EvaluacionClient evaluacionClient = mock(EvaluacionClient.class);
        PublicadorNotaKafka publicador = new PublicadorNotaKafka(outbox, evaluacionClient);

        publicador.publicarEliminada(4L, 10L, 12L, 8L);

        ArgumentCaptor<EventoRendimientoKafka> evento =
            ArgumentCaptor.forClass(EventoRendimientoKafka.class);
        verify(outbox).registrar(any(), eq(NombresKafka.TOPIC_RENDIMIENTO), eq("10"), evento.capture());

        assertThat(evento.getValue().accion()).isEqualTo(AccionEvento.ELIMINADA);
        assertThat(evento.getValue().puntaje()).isNull();
        assertThat(evento.getValue().promedio()).isNull();
        assertThat(evento.getValue().idCursoAsignatura()).isEqualTo(8L);
    }
}
