# `ms-kafka-admin`

**Módulo:** `apps/backend/ms-kafka-admin` · **Puerto:** 8095 · **Base de datos:** ninguna.

## Responsabilidad

Microservicio de control plane para administrar el clúster Kafka y provisionar los topics académicos. No consume eventos de negocio ni persiste datos. Expone topics, configuración, brokers, particiones, consumer groups, offsets y lag; el BFF y la UI administrativa lo consumen por HTTP.

## Dependencias declaradas

[`pom.xml`](../../apps/backend/ms-kafka-admin/pom.xml): Web, Actuator, Spring Kafka, Kafka Streams, Springdoc, Lombok, `core-share` y pruebas de Spring Kafka/Security. No declara JPA ni MariaDB.

## Arquitectura y provisionamiento

- `config/Adminclient.java` crea el `AdminClient` con `spring.kafka.bootstrap-servers`.
- `config/TopicProvisioningConfig.java` declara cuatro `NewTopic`: asistencias, asistencias `.DLT`, rendimiento y rendimiento `.DLT`.
- Política: 3 particiones, RF 3, `min.insync.replicas=2`, `cleanup.policy=delete`, `retention.bytes=134217728` y retención de 90 días para asistencias/DLT y 365 días para rendimiento/DLT.
- `AdminController` expone `/api/kafka` bajo `hasRole('ADMIN')` y scopes `usuarios:read/write/delete`; `AdminService` encapsula el `AdminClient`.
- `KafkaAdmin` crea topics faltantes, pero **no modifica topics existentes**. Los cambios de retención o limpieza se aplican con `PATCH /api/kafka/topics/{nombre}/config` o `kafka-configs --alter`.

## Endpoints relevantes

- `GET/POST/DELETE /api/kafka/topics/**`: listar, crear, describir, configurar, restaurar y eliminar topics.
- `GET /api/kafka/topics/{nombre}/offsets`: offsets inicial/final por partición.
- `GET /api/kafka/consumer-groups/**`: grupos, descripción, offsets, lag y reset/eliminación controlada.
- `GET /api/kafka/brokers/**` y `GET /api/kafka/cluster/status`: salud y distribución del clúster.

## Operación y pruebas

Requiere `KAFKA_BOOTSTRAP_SERVERS` y, en AWS, `SPRING_PROFILES_ACTIVE=aws`. El arranque usa `spring.kafka.admin.fail-fast=true`: si no puede crear o validar los topics, falla en vez de quedar parcialmente inicializado. Los topics DLT deben existir antes de habilitar el consumo de `ms-reportes`.

`AdminControllerSecurityTest` verifica autoridades de los endpoints; `TopicProvisioningConfigTest` verifica nombres, particiones, RF, ISR, limpieza y retención de los cuatro topics. Para operar el clúster, ver [`apps/backend/ms-kafka-admin/ReadmeKAFKA.md`](../../apps/backend/ms-kafka-admin/ReadmeKAFKA.md) y [`kafka-admin/sh-readme.md`](../../kafka-admin/sh-readme.md).
