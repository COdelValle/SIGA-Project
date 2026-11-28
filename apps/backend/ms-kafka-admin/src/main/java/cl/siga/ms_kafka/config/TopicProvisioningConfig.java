package cl.siga.ms_kafka.config;

import cl.siga.coreshare.mensajeria.NombresKafka;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class TopicProvisioningConfig {

  private static final int PARTICIONES = 3;
  private static final int FACTOR_REPLICACION = 3;
  private static final int MIN_IN_SYNC_REPLICAS = 2;
  private static final String CLEANUP_POLICY = TopicConfig.CLEANUP_POLICY_DELETE;

  // Asistencias: ventana operativa de un semestre. Rendimiento: ventana
  // histórica de un año académico. Ambos límites se pueden ajustar por entorno.
  @Value("${siga.kafka.asistencias.retention-ms:7776000000}")
  private long retencionAsistenciasMs;

  @Value("${siga.kafka.asistencias-dlt.retention-ms:7776000000}")
  private long retencionAsistenciasDltMs;

  @Value("${siga.kafka.rendimiento.retention-ms:31536000000}")
  private long retencionRendimientoMs;

  @Value("${siga.kafka.rendimiento-dlt.retention-ms:31536000000}")
  private long retencionRendimientoDltMs;

  @Value("${siga.kafka.retention-bytes:134217728}")
  private long retencionBytes;

  @Bean
  public NewTopic topicAsistencias() {
    return topic(NombresKafka.TOPIC_ASISTENCIAS, retencionAsistenciasMs);
  }

  @Bean
  public NewTopic topicAsistenciasDlt() {
    return topic(NombresKafka.TOPIC_ASISTENCIAS_DLT, retencionAsistenciasDltMs);
  }

  @Bean
  public NewTopic topicRendimiento() {
    return topic(NombresKafka.TOPIC_RENDIMIENTO, retencionRendimientoMs);
  }

  @Bean
  public NewTopic topicRendimientoDlt() {
    return topic(NombresKafka.TOPIC_RENDIMIENTO_DLT, retencionRendimientoDltMs);
  }

  private NewTopic topic(String nombre, long retencionMs) {
    return TopicBuilder.name(nombre)
      .partitions(PARTICIONES)
      .replicas(FACTOR_REPLICACION)
      .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(retencionMs))
      .config(TopicConfig.RETENTION_BYTES_CONFIG, String.valueOf(retencionBytes))
      .config(TopicConfig.CLEANUP_POLICY_CONFIG, CLEANUP_POLICY)
      .config(
        TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG,
        String.valueOf(MIN_IN_SYNC_REPLICAS)
      )
      .build();
  }
}
