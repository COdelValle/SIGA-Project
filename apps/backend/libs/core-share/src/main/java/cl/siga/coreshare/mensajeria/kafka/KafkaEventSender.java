package cl.siga.coreshare.mensajeria.kafka;

/**
 * Abstracción mínima para enviar un payload JSON a Kafka. Cada microservicio
 * que use el outbox implementa este bean con su propio KafkaTemplate.
 */
@FunctionalInterface
public interface KafkaEventSender {

    /**
     * Envía el payload y espera la confirmación del broker.
     *
     * @throws RuntimeException si el envío falla o expira.
     */
    void enviar(String topic, String clave, String payload);
}
