package cl.siga.ms_kafka.config;

import static org.assertj.core.api.Assertions.assertThat;

import cl.siga.coreshare.mensajeria.NombresKafka;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class TopicProvisioningConfigTest {

    private TopicProvisioningConfig config;

    @BeforeEach
    void setUp() {
        config = new TopicProvisioningConfig();
        ReflectionTestUtils.setField(config, "retencionAsistenciasMs", 7_776_000_000L);
        ReflectionTestUtils.setField(config, "retencionAsistenciasDltMs", 7_776_000_000L);
        ReflectionTestUtils.setField(config, "retencionRendimientoMs", 31_536_000_000L);
        ReflectionTestUtils.setField(config, "retencionRendimientoDltMs", 31_536_000_000L);
        ReflectionTestUtils.setField(config, "retencionBytes", 134_217_728L);
    }

    @Test
    void provisionaAsistenciasConRetencionOperativa() {
        verificarTopic(
            config.topicAsistencias(),
            NombresKafka.TOPIC_ASISTENCIAS,
            "7776000000");
    }

    @Test
    void provisionaRendimientoConRetencionHistorica() {
        verificarTopic(
            config.topicRendimiento(),
            NombresKafka.TOPIC_RENDIMIENTO,
            "31536000000");
    }

    @Test
    void provisionaDltConLaMismaPoliticaDelTopicOrigen() {
        verificarTopic(
            config.topicAsistenciasDlt(),
            NombresKafka.TOPIC_ASISTENCIAS_DLT,
            "7776000000");
        verificarTopic(
            config.topicRendimientoDlt(),
            NombresKafka.TOPIC_RENDIMIENTO_DLT,
            "31536000000");
    }

    private void verificarTopic(NewTopic topic, String nombre, String retencionMs) {
        assertThat(topic.name()).isEqualTo(nombre);
        assertThat(topic.numPartitions()).isEqualTo(3);
        assertThat(topic.replicationFactor()).isEqualTo((short) 3);
        assertThat(topic.configs())
            .containsEntry(TopicConfig.RETENTION_MS_CONFIG, retencionMs)
            .containsEntry(TopicConfig.RETENTION_BYTES_CONFIG, "134217728")
            .containsEntry(
                TopicConfig.CLEANUP_POLICY_CONFIG,
                TopicConfig.CLEANUP_POLICY_DELETE)
            .containsEntry(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, "2");
    }
}
