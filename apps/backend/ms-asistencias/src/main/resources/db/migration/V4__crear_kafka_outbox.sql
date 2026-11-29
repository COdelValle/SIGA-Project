CREATE TABLE IF NOT EXISTS kafka_event_outbox (
    id_evento       VARCHAR(36)   NOT NULL,
    topic           VARCHAR(160)  NOT NULL,
    clave           VARCHAR(160)  NOT NULL,
    payload         LONGTEXT      NOT NULL,
    estado          VARCHAR(16)   NOT NULL,
    intentos        INT           NOT NULL DEFAULT 0,
    proximo_intento DATETIME(6)   NOT NULL,
    creado_en       DATETIME(6)   NOT NULL,
    enviado_en      DATETIME(6)   NULL,
    ultimo_error    VARCHAR(1000) NULL,
    PRIMARY KEY (id_evento),
    INDEX idx_kafka_outbox_pendiente (estado, proximo_intento, creado_en)
);
