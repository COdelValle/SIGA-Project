package cl.siga.coreshare.mensajeria;

/** Nombres y grupos compartidos de los flujos Kafka académicos. */
public final class NombresKafka {

    private NombresKafka() {
    }

    public static final String TOPIC_ASISTENCIAS = "siga.academico.asistencias";
    public static final String TOPIC_RENDIMIENTO = "siga.academico.rendimiento";

    /** Sufijo estándar de los topics de mensajes no procesables. */
    public static final String SUFIJO_DLT = ".DLT";

    public static final String TOPIC_ASISTENCIAS_DLT = TOPIC_ASISTENCIAS + SUFIJO_DLT;
    public static final String TOPIC_RENDIMIENTO_DLT = TOPIC_RENDIMIENTO + SUFIJO_DLT;

    public static final String GRUPO_REPORTES_ASISTENCIAS = "siga-reportes-asistencias";
    public static final String GRUPO_REPORTES_RENDIMIENTO = "siga-reportes-rendimiento";

    public static String dltDe(String topic) {
        return topic + SUFIJO_DLT;
    }
}
