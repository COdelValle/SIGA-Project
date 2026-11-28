package cl.siga.coreshare.mensajeria;

/**
 * Mensaje consumido con datos inválidos o incompletos. Es un error permanente:
 * no se reintenta y el consumidor lo rechaza hacia la DLQ de RabbitMQ o hacia
 * el topic DLT de Kafka, según el flujo.
 */
public class EventoInvalidoException extends RuntimeException {

    public EventoInvalidoException(String mensaje) {
        super(mensaje);
    }
}
