package cl.siga.coreshare.mensajeria;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class NombresKafkaTest {

    @Test
    void losTopicsDltUsanElSufijoEstandar() {
        assertThat(NombresKafka.TOPIC_ASISTENCIAS_DLT)
            .isEqualTo("siga.academico.asistencias.DLT");
        assertThat(NombresKafka.TOPIC_RENDIMIENTO_DLT)
            .isEqualTo("siga.academico.rendimiento.DLT");
        assertThat(NombresKafka.dltDe(NombresKafka.TOPIC_ASISTENCIAS))
            .isEqualTo(NombresKafka.TOPIC_ASISTENCIAS_DLT);
        assertThat(NombresKafka.dltDe(NombresKafka.TOPIC_RENDIMIENTO))
            .isEqualTo(NombresKafka.TOPIC_RENDIMIENTO_DLT);
    }
}
