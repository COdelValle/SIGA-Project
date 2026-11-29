# `ms-reportes`

**Módulo:** `apps/backend/ms-reportes` · **Puerto:** 8093 · **BD:** `siga_reportes_db`.

## Responsabilidad y datos

Consume los eventos académicos de asistencia y rendimiento y mantiene proyecciones idempotentes para reportes y alertas de riesgo. Persiste proyecciones, alertas y el registro `eventos_reportes_procesados` que deduplica por `idEvento`. No es dueño de asistencias, notas ni evaluaciones: su base es una proyección derivada.

Fuentes principales: `config/KafkaConsumerConfig.java`, `mensajeria/ReporteKafkaListener.java`, `service/ReporteProcesamientoService.java`, `mensajeria/PublicadorAlertaRiesgo.java`, repositorios de proyecciones/alertas y migraciones Flyway.

## Dependencias declaradas

[`pom.xml`](../../apps/backend/ms-reportes/pom.xml): Web, Validation, JPA/MariaDB, Flyway, Spring Kafka, Actuator, Springdoc, `core-share` y Testcontainers MariaDB/Kafka/JUnit.

## Integraciones y patrones

- Consume `siga.academico.asistencias` con el grupo `siga-reportes-asistencias` y `siga.academico.rendimiento` con `siga-reportes-rendimiento`.
- Usa `AckMode.RECORD`, `enable.auto.commit=false`, `max.poll.records=100`, sesión de 45 s y `CooperativeStickyAssignor`. La concurrencia se controla con `SIGA_KAFKA_CONSUMER_CONCURRENCY` (default 1).
- `DefaultErrorHandler` con `FixedBackOff(1000L, 2L)` y `DeadLetterPublishingRecoverer` hacia `<topic>.DLT`. Los errores permanentes (`EventoInvalidoException`, deserialización) van directo al DLT; los transitorios se reintentan 2 veces. `setCommitRecovered(true)` confirma el offset recuperado.
- La validación de payload usa Jakarta Validation; un payload inválido se considera error permanente.
- Las alertas se publican por RabbitMQ mediante el outbox de notificaciones, no directamente al broker.
- La idempotencia se apoya en `idEvento` y en restricciones de la base; una redelivery se ignora.

## Pruebas y operación

`ReporteProcesamientoServiceTest` cubre validación, deduplicación y cálculo de riesgo; `KafkaConsumerConfigTest` verifica destino DLT, partición, key, headers y `AckMode.RECORD`; `MigracionesTest` valida el esquema con Testcontainers cuando Docker está disponible.

Para verificar el flujo completo: publicar un evento sintético, comprobar proyección y alerta, publicar un payload inválido y confirmar que aparece en el DLT y que el offset del grupo avanzó. La guía está en [`docs/pruebas-manuales-ep3-aws.md`](../../docs/pruebas-manuales-ep3-aws.md).
