# Provisionamiento de topics Kafka – SIGA Académico

## 1. Propósito

El módulo `ms-kafka-admin` provisiona y administra los topics de eventos académicos de asistencia y rendimiento. `ms-asistencias` y `ms-notas` publican eventos tipados; `ms-reportes` los consume para mantener proyecciones y calcular alertas.

Kafka complementa RabbitMQ: conserva un log particionado que permite consumir y volver a leer eventos para analítica; RabbitMQ conserva los flujos existentes de colas, notificaciones, confirmaciones y DLQ. Esta extensión no reemplaza esos flujos RabbitMQ.

## 2. Configuración vigente

`TopicProvisioningConfig.java` declara cuatro topics: los dos de negocio y sus DLT. La plantilla AWS y el Compose local inyectan los mismos valores por defecto.

| Topic | Particiones | Factor de replicación | `min.insync.replicas` | `cleanup.policy` | `retention.ms` | `retention.bytes` |
|---|---:|---:|---:|---|---:|---:|
| `siga.academico.asistencias` | 3 | 3 | 2 | `delete` | `7776000000` (90 días) | `134217728` (128 MiB por partición) |
| `siga.academico.asistencias.DLT` | 3 | 3 | 2 | `delete` | `7776000000` (90 días) | `134217728` |
| `siga.academico.rendimiento` | 3 | 3 | 2 | `delete` | `31536000000` (365 días) | `134217728` |
| `siga.academico.rendimiento.DLT` | 3 | 3 | 2 | `delete` | `31536000000` (365 días) | `134217728` |

Los valores se pueden sobrescribir por entorno con `SIGA_KAFKA_ASISTENCIAS_RETENTION_MS`, `SIGA_KAFKA_RENDIMIENTO_RETENTION_MS`, sus equivalentes `*_DLT_RETENTION_MS` y `SIGA_KAFKA_RETENTION_BYTES`.

El mínimo ISR del clúster es 2 (`KAFKA_MIN_INSYNC_REPLICAS`) y la creación automática de topics está deshabilitada (`KAFKA_AUTO_CREATE_TOPICS_ENABLE=false`). La retención de offsets de los consumer groups es de 7 días (`KAFKA_OFFSETS_RETENTION_MINUTES=10080`).

## 3. Topics, claves y orden

### `siga.academico.asistencias`

- Productor: `ms-asistencias`.
- Consumidor: `ms-reportes`, grupo `siga-reportes-asistencias`.
- Clave: `idEstudiante` como texto.
- DTO: `EventoAsistenciaKafka`.
- DLT: `siga.academico.asistencias.DLT`.

### `siga.academico.rendimiento`

- Productor: `ms-notas`.
- Consumidor: `ms-reportes`, grupo `siga-reportes-rendimiento`.
- Clave: `idEstudiante` como texto.
- DTO: `EventoRendimientoKafka`.
- DLT: `siga.academico.rendimiento.DLT`.

La clave se mantiene deliberadamente en `idEstudiante`: todos los eventos de un estudiante dentro de un mismo topic quedan asociados a una clave y conservan su orden en esa partición. El hash de la clave distribuye distintos estudiantes entre las tres particiones y permite paralelismo. Kafka no garantiza orden global entre particiones ni entre los dos topics.

### Topics DLT

Cada topic de negocio tiene un DLT con el sufijo `.DLT`. `DeadLetterPublishingRecoverer` conserva la partición y la key del registro original; por eso los DLT tienen las mismas tres particiones que su topic origen. Un topic DLT con menos particiones haría fallar la publicación de recuperación.

## 4. Justificación de particiones y réplicas

- **Tres particiones** distribuyen los eventos y ofrecen hasta tres unidades de paralelismo por grupo. La clave por estudiante mantiene afinidad y orden por estudiante dentro de cada topic.
- **Factor de replicación tres** coloca una réplica de cada partición en cada uno de los tres brokers configurados.
- **Mínimo de ISR dos** exige dos réplicas sincronizadas para confirmar escrituras con `acks=all`. La pérdida aislada de un broker puede conservar dos réplicas sincronizadas; con dos brokers fuera de servicio, la escritura debe rechazarse para proteger la durabilidad.
- **Límite de disponibilidad:** los tres brokers y los tres ZooKeeper viven en una sola EC2. La topología permite probar tolerancia a fallas de proceso/broker, pero no tolerancia a la pérdida del host, EBS o zona de disponibilidad.

## 5. Retención y políticas de limpieza

La política `delete` conserva eventos hasta que alcanzan la retención temporal o el límite por tamaño. Esto permite reprocesar un historial reciente sin convertir Kafka en el almacenamiento permanente de los datos académicos: las proyecciones se persisten en `siga_reportes_db`.

La diferenciación responde al valor y volumen de cada flujo:

- **Asistencias:** 90 días y 128 MiB por partición. Es un flujo de mayor volumen y valor operativo; la ventana cubre un semestre para reprocesar incidencias sin conservar todo el historial en Kafka.
- **Rendimiento:** 365 días y 128 MiB por partición. Es un flujo de menor volumen y valor histórico; la ventana permite recalcular un año académico.
- **DLT:** la misma ventana que el topic origen para conservar evidencia y permitir reprocesamiento.
- **`cleanup.policy=delete`:** los eventos son inmutables y compactar por `idEstudiante` eliminaría eventos históricos necesarios para recalcular. Por eso no se usa `compact` ni `compact,delete`.
- **`retention.bytes`:** es un límite de seguridad por partición para acotar el EBS compartido. Tiempo y tamaño son condiciones independientes; el segmento se elimina cuando se cumple cualquiera de las dos.

`KafkaAdmin` y los beans `NewTopic` crean topics faltantes, pero **no modifican la configuración de topics existentes**. Para aplicar una nueva retención a un clúster ya desplegado se debe usar `PATCH /api/kafka/topics/{nombre}/config` de `ms-kafka-admin` o `kafka-configs --alter`; no basta con redesplegar `ms-kafka-admin`.

## 6. Errores, DLT y resiliencia

`ms-reportes` configura un `DefaultErrorHandler` con `FixedBackOff(1000L, 2L)` y un `DeadLetterPublishingRecoverer` hacia `<topic>.DLT`:

- **Error permanente** (`EventoInvalidoException`, payload nulo o inválido): no se reintenta y se publica directamente en el DLT.
- **Error de deserialización** (`DeserializationException`): se considera no reintentable y se publica en el DLT; el valor puede ser nulo o conservarse como bytes/base64 y el header de excepción conserva el dato original.
- **Error transitorio** (por ejemplo, una falla temporal de base de datos): se reintenta 2 veces con 1 segundo de espera. Si persiste, se publica en el DLT.
- **Avance de offset:** el handler usa `setCommitRecovered(true)` y el contenedor usa `AckMode.RECORD`; cuando el DLT confirma la publicación, el offset del registro recuperado se confirma y el consumidor continúa con el siguiente registro.
- **DLT no disponible:** si la publicación al DLT falla, no se confirma el offset y el registro se vuelve a entregar. Se prioriza no perder el evento; el consumidor se detiene en esa partición hasta que el DLT esté disponible.

El DLT conserva la key, la partición, los headers originales y los headers `kafka_dlt-*` (`kafka_dlt-original-topic`, `kafka_dlt-original-partition`, `kafka_dlt-original-offset`, `kafka_dlt-exception-fqcn`, `kafka_dlt-exception-message`, `kafka_dlt-exception-stacktrace`). Para un fallo de deserialización, el dato original puede conservarse como bytes/base64 en el valor o en el header de excepción.

Los productores usan `acks=all` e idempotencia. La publicación sigue siendo asíncrona y no existe un outbox Kafka: la base de datos es la fuente de verdad y Kafka es una proyección. La deduplicación se apoya en `idEvento`: un evento ya registrado en `eventos_reportes_procesados` se ignora.

## 7. Consumer groups y offsets

Cada topic tiene un consumer group propio para que las proyecciones de asistencia y rendimiento escalen de forma independiente:

| Grupo | Topic | Ack mode | Auto offset reset | Máximo de consumidores útiles |
|---|---|---|---:|---:|
| `siga-reportes-asistencias` | `siga.academico.asistencias` | `RECORD` | `earliest` | 3 |
| `siga-reportes-rendimiento` | `siga.academico.rendimiento` | `RECORD` | `earliest` | 3 |

Política vigente:

- `enable.auto.commit=false` y commit por registro (`AckMode.RECORD`); el offset se confirma después de procesar el registro o de recuperarlo hacia el DLT.
- `allow.auto.create.topics=false`; los topics deben existir.
- `max.poll.records=100`.
- `session.timeout.ms=45000`, `heartbeat.interval.ms=3000` y `max.poll.interval.ms=300000`.
- `partition.assignment.strategy=CooperativeStickyAssignor` para rebalanceos incrementales.
- `concurrency` configurable con `SIGA_KAFKA_CONSUMER_CONCURRENCY`; por defecto 1. Se puede subir hasta 3 para usar todas las particiones.
- La retención de offsets del broker es de 7 días. Si un grupo queda inactivo más tiempo, sus offsets expiran; con `auto.offset.reset=earliest` reprocesa el historial retenido y la idempotencia por `idEvento` evita duplicados.
- Con tres particiones, hasta tres consumidores de cada grupo pueden procesar particiones en paralelo; consumidores adicionales quedan sin asignación mientras no aumente el número de particiones.
- Reiniciar o escalar consumidores provoca rebalanceos; `CooperativeStickyAssignor` reduce el impacto. No se usa membresía estática (`group.instance.id`).
- Los offsets, el lag y el estado de cada grupo se pueden consultar con Kafka UI, la CLI y los endpoints de `ms-kafka-admin`.

## 8. Provisionamiento

`TopicProvisioningConfig.java` declara los cuatro beans `NewTopic`; Kafka los crea mediante `KafkaAdmin` al iniciar `ms-kafka-admin`. La creación automática del broker está deshabilitada, por lo que el despliegue debe comprobar explícitamente la presencia y metadatos de los cuatro topics.

El DLT debe existir antes de que llegue el primer mensaje defectuoso. Si `ms-reportes` arranca antes que `ms-kafka-admin`, el publicador de DLT falla y el consumidor reintenta; no se pierde el registro, pero la partición no avanza hasta que el topic exista. En un despliegue ordenado, `ms-kafka-admin` debe completar la provisión antes de habilitar el consumo.

Kafka UI se conecta a los tres brokers. En AWS, Caddy debe publicar la interfaz en un hostname separado con Basic Auth configurada mediante los secrets `KAFKA_UI_USER` y `KAFKA_UI_PASSWORD_HASH`. La contraseña en texto plano no se recupera del hash: se ingresa solo en el navegador y nunca se registra en capturas o logs.

## 9. Guía de verificación

Los pasos reproducibles de pruebas locales, AWS, Kafka UI, métricas, recuperación de brokers, DLT y evidencia están en [`../../../docs/pruebas-manuales-ep3-aws.md`](../../../docs/pruebas-manuales-ep3-aws.md). La recorrida función por función de Kafka UI está en [`../../../docs/pruebas-manuales-kafka-ui.md`](../../../docs/pruebas-manuales-kafka-ui.md).
