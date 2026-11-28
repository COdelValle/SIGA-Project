# Prueba manual de Kafka UI

Guía reproducible para comprobar cada función de Kafka UI (`v0.7.2`) en el stack local de SIGA: dashboard, brokers, topics, mensajes, consumer groups, configuración, estadísticas y manejo de errores con DLT.

> **Alcance:** Kafka UI es una consola de administración. `Produce Message`, `Clear messages`, `Remove Topic`, `Recreate Topic`, `Reset offset` y `Delete consumer group` modifican el clúster real. Para las pruebas destructivas usa el topic temporal `siga.prueba.kafka-ui` y el grupo temporal `siga-prueba-ui`. No elimines ni purgues los topics `siga.academico.*` ni los grupos `siga-reportes-*`.

## 0. Preparación

1. Verifica que el stack esté arriba:

   ```bash
   docker compose ps
   ```

   Deben estar `healthy` los tres brokers, los tres ZooKeeper, `ms-reportes`, `ms-kafka-admin`, MariaDB y RabbitMQ.

2. Abre Kafka UI local:

   ```text
   http://localhost:8096
   ```

   Si Docker Desktop no responde o el comando `docker` queda colgado, sigue el diagnóstico de [`testing-login.md`](testing-login.md#41-si-docker-desktop-no-responde).

3. Verifica el clúster `siga-cluster` y los menús laterales:
   - `Dashboard`
   - `Brokers`
   - `Topics`
   - `Consumers`

4. Nombres usados en la prueba:
   - Topic temporal: `siga.prueba.kafka-ui`
   - Copia temporal: `siga.prueba.kafka-ui-copia`
   - Consumer group temporal: `siga-prueba-ui`

5. Si se prueba en AWS, la URL es el hostname de Kafka UI protegido por Caddy. No copies credenciales ni el hash Basic Auth en capturas o evidencias.

## 1. Dashboard

**Ruta:** `Dashboard`.

1. Verifica los indicadores superiores:
   - `Online`: `1`
   - `Offline`: `0`
2. En la tabla del clúster comprueba:
   - `Cluster name`: `siga-cluster`
   - `Version`: `3.5-IV2`
   - `Brokers count`: `3`
   - `Topics`: `5` antes de crear el topic temporal (cuatro de negocio y `__consumer_offsets`)
   - `Partitions`: `62` antes de crear el topic temporal
   - `Production` / `Consumption`: pueden aparecer en `0 Bytes` si el clúster está inactivo.

**Resultado esperado:** el clúster aparece online, con tres brokers y los cuatro topics de negocio disponibles.

## 2. Brokers

**Ruta:** `Brokers`.

### 2.1 Vista general

1. Espera a que desaparezca el spinner; esta página puede tardar unos segundos.
2. Verifica:
   - `Broker Count`: `3`
   - `Active Controller`: el broker que ejerza como controller
   - `Version`: `3.5-IV2`
   - `Partitions` → `Online`: `62 of 62`
   - `URP`: `0`
   - `In Sync Replicas`: `186 of 186`
   - `Out Of Sync Replicas`: `0`
3. En la tabla comprueba:
   - Broker IDs `1`, `2`, `3`
   - Hosts `kafka-1`, `kafka-2`, `kafka-3`
   - Puerto `29092`
   - `Online partitions`: `62` en cada broker

### 2.2 Detalle de un broker

1. Haz clic en el broker `1`.
2. Verifica las pestañas:
   - `Log directories`
   - `Configs`
   - `Metrics`
3. En `Log directories` comprueba `/var/lib/kafka/data`, con `5` topics y `62` particiones.

### 2.3 Configs del broker

1. Abre `Configs`.
2. En `Search by Key or Value` busca `min.insync.replicas`.
   - Valor esperado: `2`
   - Origen esperado: `STATIC_BROKER_CONFIG`
3. Busca `offsets.retention.minutes`.
   - Valor esperado: `10080` (7 días)
4. No modifiques configuraciones de broker en esta prueba.

### 2.4 Metrics

1. Abre `Metrics`.
2. En esta instalación puede aparecer vacío (`{"metrics":[]}`) porque no está configurado el exporter JMX.
3. No es un fallo del flujo Kafka: el resto de la UI y los brokers siguen operativos.

## 3. Topics: listado, búsqueda y filtros

**Ruta:** `Topics`.

1. Verifica que aparezcan:
   - `siga.academico.asistencias`
   - `siga.academico.asistencias.DLT`
   - `siga.academico.rendimiento`
   - `siga.academico.rendimiento.DLT`
   - `__consumer_offsets` (interno)
2. Comprueba las columnas:
   - `Topic Name`
   - `Partitions`: `3` en los cuatro topics de negocio
   - `Out of sync replicas`: `0`
   - `Replication Factor`: `3`
   - `Number of messages`
   - `Size`
3. Usa `Search by Topic Name`:
   - Escribe `siga.academico.asistencias`.
   - Deben quedar el topic y su DLT.
   - Borra la búsqueda.
4. Prueba `Show Internal Topics`:
   - Activado: aparece `__consumer_offsets`.
   - Desactivado: desaparece.

**Resultado esperado:** los cuatro topics de negocio están presentes, con 3 particiones y RF 3.

## 4. Crear un topic temporal

**Ruta:** `Topics` → `Add a Topic`.

1. Completa:
   - `Topic Name *`: `siga.prueba.kafka-ui`
   - `Number of Partitions *`: `3`
   - `Cleanup policy`: `Delete`
   - `Min In Sync Replicas`: `2`
   - `Replication Factor`: `3`
   - `Time to retain data (in ms)`: `86400000` (1 día) o botón `1 day`
   - `Max size on disk in GB`: `Not Set`
   - `Maximum message size in bytes`: valor por defecto
2. En `Custom parameters` agrega:
   - Parámetro: `retention.bytes`
   - Valor: `1048576` (1 MiB)
3. Haz clic en `Create topic`.
4. Verifica en la lista:
   - 3 particiones
   - 0 réplicas fuera de sincronización
   - RF 3
   - 0 mensajes

**Resultado esperado:** el topic temporal se crea sin afectar los topics de negocio.

## 5. Topic Overview

1. Abre `siga.prueba.kafka-ui`.
2. En `Overview` verifica:
   - `Partitions`: `3`
   - `Replication Factor`: `3`
   - `URP`: `0`
   - `In Sync Replicas`: `9 of 9`
   - `Clean Up Policy`: `DELETE`
   - `Message Count`: `0`
3. Revisa la tabla de particiones:
   - `Partition ID`: 0, 1, 2
   - `Replicas`: tres brokers por partición
   - `First Offset`, `Next Offset` y `Message Count`

## 6. Produce Message

**Ruta:** topic temporal → `Produce Message`.

1. Abre `siga.prueba.kafka-ui` → `Produce Message`.
2. Completa:
   - `Partition`: `Partition #0`
   - `Key Serde`: `String`
   - `Value Serde`: `String`
   - `Keep contents`: desmarcado
   - `Key`: `10`
   - `Value`:

     ```json
     {"idAsistencia":999001,"idEstudiante":10,"idCursoAsignatura":1,"fecha":"2026-11-28","estado":"AUSENTE","justificacion":null,"porcentajeInasistencia":60.0,"totalRegistros":10,"totalInasistencias":6,"timestamp":"2026-11-28T12:00:00","idEvento":"manual-ui-20261128-01","correlationId":"manual-ui-corr-01"}
     ```

   - `Headers`: `{}` o prueba `{"origen":"kafka-ui"}`
3. Haz clic en `Produce Message`.
4. Repite con key `20` y otro `idEvento`, por ejemplo `manual-ui-20261128-02`.
5. Cierra el panel con `Close`.

**Resultado esperado:** el `Message Count` del topic temporal aumenta y los mensajes aparecen en `Messages`.

## 7. Messages

**Ruta:** topic temporal → `Messages`.

1. Configura:
   - `Seek Type`: `Offset`
   - `Offset`: `0`
   - `Partitions`: todas
   - `Key Serde`: `String`
   - `Value Serde`: `String`
2. Haz clic en `Submit`.
3. Verifica las columnas `Offset`, `Partition`, `Timestamp`, `Key Preview`, `Value Preview` y el contador `messages consumed`.
4. Haz clic en una fila de mensaje y revisa el detalle:
   - Pestañas `Key`, `Value`, `Headers`
   - `Timestamp` y `Timestamp type`
   - `Key Serde` y `Size`
   - `Value Serde` y `Size`
5. Prueba `Search` con `manual-ui-20261128-01`.
6. Prueba `Add Filters` con filtros Groovy:
   - `keyAsText == "10"`
   - `value != null && value.idEvento != null`
   - `valueAsText.contains("manual-ui")`
7. Prueba el orden `Oldest First` y la paginación con `Next →` / `← Back`.

**Resultado esperado:** los mensajes se leen con key y value correctos; los filtros reducen la lista.

## 8. Consumers del topic

**Ruta:** topic → `Consumers`.

1. Abre `siga.academico.asistencias` → `Consumers`.
2. Verifica:
   - `Consumer Group ID`: `siga-reportes-asistencias`
   - `Active Consumers`: `1`
   - `Consumer Lag`: `0`
   - `Coordinator`: broker correspondiente
   - `State`: `STABLE`
3. Haz clic en el grupo y revisa:
   - `State`: `STABLE`
   - `Members`: `1`
   - `Assigned Topics`: `1`
   - `Assigned Partitions`: `3`
   - `Total lag`: `0`
4. Repite con `siga.academico.rendimiento`:
   - Grupo `siga-reportes-rendimiento`
   - `Total lag`: `0`

> En la lista global de `Consumers`, esta versión puede mostrar `Consumer Lag: N/A`; el valor confiable está en el detalle del grupo.

## 9. Consumer groups: detalle, reset y eliminación

**Ruta:** `Consumers`.

### 9.1 Ver grupos reales

1. Deben aparecer `siga-reportes-asistencias` y `siga-reportes-rendimiento`.
2. Abre cada uno y verifica `STABLE`, `Members: 1`, `Assigned Topics: 1`, `Assigned Partitions: 3` y `Total lag: 0`.

### 9.2 Crear un grupo temporal

Para probar `Reset offset` y `Delete consumer group` sin tocar los grupos reales:

```bash
docker exec -it kafka-1 kafka-console-consumer \
  --bootstrap-server kafka-1:29092 \
  --topic siga.prueba.kafka-ui \
  --group siga-prueba-ui \
  --from-beginning \
  --max-messages 1
```

El comando termina y deja `siga-prueba-ui` en estado `EMPTY`.

### 9.3 Reset offset

1. Abre `siga-prueba-ui` en `Consumers`.
2. Abre el menú de tres puntos.
3. Selecciona `Reset offset`.
4. Completa:
   - `Topic`: `siga.prueba.kafka-ui`
   - `Reset Type`: `EARLIEST`
   - `Partitions`: las tres
5. Haz clic en `Reset Offsets`.
6. Verifica que el offset vuelva al inicio y que `Total lag` refleje los mensajes disponibles.

### 9.4 Delete consumer group

1. Abre el menú de tres puntos de `siga-prueba-ui`.
2. Selecciona `Delete consumer group`.
3. Confirma.
4. Verifica que el grupo desaparezca.

**No uses `Reset offset` ni `Delete consumer group` sobre `siga-reportes-asistencias` o `siga-reportes-rendimiento` durante una prueba normal.**

## 10. Settings y Edit settings

**Ruta:** topic → `Settings`.

1. Abre `siga.academico.asistencias` → `Settings`.
2. Verifica:
   - `cleanup.policy`: `delete`
   - `min.insync.replicas`: `2`
   - `retention.ms`: `7776000000` (90 días)
   - `retention.bytes`: `134217728` (128 MiB)
3. Repite en `siga.academico.rendimiento`:
   - `retention.ms`: `31536000000` (365 días)
4. Repite en ambos DLT y comprueba que conservan la retención de su origen.

### Editar un topic temporal

1. Abre `siga.prueba.kafka-ui`.
2. Menú de tres puntos → `Edit settings`.
3. Verifica los campos:
   - `Cleanup policy`
   - `Min In Sync Replicas`
   - `Time to retain data (in ms)`
   - Botones rápidos `12 hours`, `1 day`, `2 days`, `7 days`, `4 weeks`
   - `Max size on disk in GB`
   - `Maximum message size in bytes`
   - `Custom parameters`
4. Cambia `Time to retain data (in ms)` a `172800000` (2 días).
5. Haz clic en `Update topic`.
6. Vuelve a `Settings` y verifica `retention.ms=172800000`.
7. Restaura el valor a `86400000` o elimina el topic al final.

### Danger Zone

En el mismo formulario aparecen:

- `Edit number of partitions`
- `Edit replication factor`

Para el topic temporal puedes probar aumentar particiones de `3` a `4` y `Submit`. No disminuyas particiones: Kafka no lo permite. No cambies el replication factor de los topics de negocio sin un plan de reasignación.

## 11. Clear messages y Purge

### 11.1 Clear messages

1. Abre `siga.prueba.kafka-ui`.
2. Menú de tres puntos → `Clear messages`.
3. Confirma.
4. Verifica que `Message Count` quede en `0` y `Messages` no muestre filas.

`Clear messages` solo está permitido en topics con política `DELETE`.

### 11.2 Purge desde la lista

1. Vuelve a `Topics`.
2. Marca el checkbox de `siga.prueba.kafka-ui`.
3. Verifica que se habilite `Purge messages of selected topics`.
4. Haz clic y confirma.
5. Verifica que el topic temporal quede sin mensajes.

## 12. Copy, Recreate y Remove topic

### 12.1 Copy

1. En `Topics`, marca `siga.prueba.kafka-ui`.
2. Haz clic en `Copy selected topic`.
3. Usa el nombre `siga.prueba.kafka-ui-copia`.
4. Verifica que la copia tenga la misma política y 3 particiones.

### 12.2 Recreate

1. Abre `siga.prueba.kafka-ui`.
2. Menú de tres puntos → `Recreate Topic`.
3. Confirma.
4. Verifica que el topic siga existiendo, pero con `Message Count: 0`.

### 12.3 Remove

1. Abre `siga.prueba.kafka-ui-copia`.
2. Menú de tres puntos → `Remove Topic`.
3. Confirma.
4. Verifica que desaparezca de `Topics`.
5. Repite al final con `siga.prueba.kafka-ui`.

**Nunca uses `Recreate Topic` ni `Remove Topic` sobre los topics `siga.academico.*`.**

## 13. Statistics

**Ruta:** topic → `Statistics`.

1. Abre `siga.prueba.kafka-ui` con al menos 2 mensajes.
2. Entra a `Statistics`.
3. Haz clic en `Start Analysis`.
4. Verifica:
   - `Messages` → `Total number`
   - `Offsets min-max`
   - `Timestamp min-max`
   - `Null keys`, `Unique keys`, `Null values`, `Unique values`
   - `Key size`: total, mínimo, máximo, promedio y percentiles
   - `Value size`: total, mínimo, máximo, promedio y percentiles
   - Tabla por partición: `Partition ID`, `Total Messages`, `Min Offset`, `Max Offset`
5. Haz clic en `Restart Analysis` y verifica que se pueda recalcular.

## 14. Prueba DLT de extremo a extremo

Esta prueba comprueba que un mensaje defectuoso se publica en el topic `.DLT` y que el consumidor avanza de offset.

### 14.1 Payload inválido

> Si el DLT ya tiene registros de pruebas anteriores, puedes usarlos como evidencia. Busca un mensaje con `kafka_dlt-exception-cause-fqcn=EventoInvalidoException` o `kafka_dlt-exception-fqcn=DeserializationException`. Para generar uno nuevo, sigue estos pasos con un `idEvento` único.

1. Abre `siga.academico.asistencias` → `Produce Message`.
2. Usa:
   - `Partition`: `Partition #0`
   - `Key Serde`: `String`
   - `Value Serde`: `String`
   - `Key`: `10`
   - `Value`: un JSON **sin `idEstudiante`**:

     ```json
     {"idAsistencia":999002,"idCursoAsignatura":1,"fecha":"2026-11-28","estado":"AUSENTE","justificacion":null,"porcentajeInasistencia":60.0,"totalRegistros":10,"totalInasistencias":6,"timestamp":"2026-11-28T12:10:00","idEvento":"manual-dlt-20261128-01","correlationId":"manual-dlt-corr-01"}
     ```

   - `Headers`: `{}`
3. Haz clic en `Produce Message` y espera unos segundos.
4. Abre `siga.academico.asistencias.DLT` → `Messages`.
5. Configura `Offset=0`, todas las particiones, `String`/`String` y `Submit`.
6. Si hay registros anteriores, usa `Search` con el `idEvento` nuevo o avanza con `Next →`.
7. Abre el mensaje nuevo y entra a `Headers`.

Verifica headers como:

- `kafka_dlt-original-topic`
- `kafka_dlt-original-partition`
- `kafka_dlt-original-offset`
- `kafka_dlt-original-timestamp`
- `kafka_dlt-original-consumer-group`
- `kafka_dlt-exception-fqcn`
- `kafka_dlt-exception-cause-fqcn`
- `kafka_dlt-exception-message`
- `kafka_dlt-exception-stacktrace`

**Resultado esperado:** el mensaje inválido aparece en el DLT con el payload original y la causa `EventoInvalidoException` / `Payload Kafka inválido`.

### 14.2 JSON malformado

1. Vuelve a `siga.academico.asistencias` → `Produce Message`.
2. Usa key `10` y value:

   ```text
   {esto no es json}
   ```

3. Produce el mensaje.
4. Abre el DLT y verifica el nuevo registro:
   - `kafka_dlt-exception-fqcn`: `DeserializationException`
   - `kafka_dlt-exception-message`: `failed to deserialize`
   - El value puede aparecer como base64, por ejemplo `"e2VzdG8gbm8gZXMganNvbn0="`.
5. En `Headers` verifica la causa `JsonParseException`.

### 14.3 Verificar que el offset avanzó

1. Ve a `Consumers` → `siga-reportes-asistencias`.
2. Verifica `Total lag: 0`.
3. Para ver los offsets exactos por partición:

   ```bash
   docker exec kafka-1 kafka-consumer-groups \
     --bootstrap-server kafka-1:29092 \
     --describe --group siga-reportes-asistencias
   ```

   Debes ver `CURRENT-OFFSET = LOG-END-OFFSET` y `LAG = 0`.

4. Opcional: verifica que no se guardó la proyección:

   ```bash
   # Exporta DB_USER y DB_PASS desde .env antes de ejecutar.
   docker exec -e MYSQL_PWD="$DB_PASS" mariadb-reportes \
     mariadb -u"$DB_USER" -D siga_reportes_db \
     -e "SELECT COUNT(*) FROM proyecciones_asistencia WHERE id_evento LIKE 'manual-dlt-%';"
   ```

   Resultado esperado: `0`.

## 15. Reintentos con un error transitorio (opcional)

Este caso muestra los dos reintentos antes del DLT.

1. Detén la base de datos de reportes:

   ```bash
   docker compose stop mariadb-reportes
   ```

2. Desde Kafka UI produce un evento **válido** en `siga.academico.asistencias`.
3. Observa los logs:

   ```bash
   docker logs -f ms-reportes
   ```

   Deberías ver:

   ```text
   Fallo Kafka intento 1 ...
   Fallo Kafka intento 2 ...
   Fallo Kafka intento 3 ...
   Mensaje Kafka no procesable; se publica en DLT ...
   ```

4. Verifica el mensaje en `siga.academico.asistencias.DLT`.
5. Reinicia la base:

   ```bash
   docker compose start mariadb-reportes
   ```

El error permanente va directo al DLT; el transitorio se reintenta dos veces y luego también se publica en el DLT. Como la base estaba caída, el evento válido quedará en el DLT; si quieres procesarlo, vuelve a publicarlo en `siga.academico.asistencias` después de recuperar MariaDB.

## 16. Limpieza final

1. Elimina `siga.prueba.kafka-ui-copia` si existe.
2. Elimina `siga.prueba.kafka-ui`.
3. Elimina el consumer group `siga-prueba-ui` si quedó.
4. No elimines los cuatro topics de negocio.
5. Los eventos DLT de prueba puedes dejarlos como evidencia o purgarlos solo si está autorizado.
6. Verifica que queden:
   - `siga.academico.asistencias`
   - `siga.academico.asistencias.DLT`
   - `siga.academico.rendimiento`
   - `siga.academico.rendimiento.DLT`
   - `__consumer_offsets`

## 17. Checklist

| Función | Ruta | Resultado esperado |
|---|---|---|
| Dashboard | `Dashboard` | 1 online, 3 brokers, 62 particiones |
| Brokers | `Brokers` | 3 brokers, URP 0, ISR 186/186 |
| Configs broker | Broker 1 → `Configs` | `min.insync.replicas=2`, `offsets.retention.minutes=10080` |
| Listar topics | `Topics` | 4 topics de negocio + interno |
| Crear topic | `Add a Topic` | Topic temporal 3/3, min ISR 2 |
| Overview | Topic → `Overview` | 3 particiones, RF 3, URP 0 |
| Producir | `Produce Message` | Mensaje visible en `Messages` |
| Leer mensajes | `Messages` | Key, value, timestamp y headers |
| Filtros | `Messages` → `Add Filters` | Filtro Groovy aplicado |
| Consumers topic | Topic → `Consumers` | `siga-reportes-*` STABLE, lag 0 |
| Consumer groups | `Consumers` | 1 miembro, 3 particiones, lag 0 |
| Reset offset | Grupo temporal → menú | Offset reiniciado |
| Delete group | Grupo temporal → menú | Grupo eliminado |
| Settings | Topic → `Settings` | Retención y cleanup correctos |
| Edit settings | Menú → `Edit settings` | Cambio aplicado y visible |
| Clear messages | Menú → `Clear messages` | Topic temporal vacío |
| Copy topic | `Copy selected topic` | Copia creada |
| Recreate topic | Menú → `Recreate Topic` | Topic vacío, misma política |
| Remove topic | Menú → `Remove Topic` | Topic eliminado |
| Statistics | Topic → `Statistics` | Conteos y tamaños calculados |
| DLT inválido | `asistencias.DLT` | Headers `kafka_dlt-*` y causa |
| DLT deserialización | `asistencias.DLT` | `DeserializationException` |
| Offset avanzado | `Consumers` + CLI | `CURRENT-OFFSET = LOG-END-OFFSET` |

## Referencias

- [Guía manual EP3: Kafka, AWS y evidencia](pruebas-manuales-ep3-aws.md)
- [Provisionamiento de topics Kafka](../apps/backend/ms-kafka-admin/ReadmeKAFKA.md)
- [Administración de Kafka por consola](../kafka-admin/sh-readme.md)
