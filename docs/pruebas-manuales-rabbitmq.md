# Prueba manual de RabbitMQ con la Management UI

Guía reproducible para comprobar la topología, publicación/consumo, ACK/NACK, DLQ, errores y tolerancia a fallos del clúster RabbitMQ de SIGA usando la interfaz de administración (`Management UI`) y, como apoyo, `rabbitmqctl` y los logs de los servicios.

> **Alcance:** RabbitMQ `4.3.6-management-alpine`, clúster de dos nodos (`rabbit@rabbitmq1` y `rabbit@rabbitmq2`) sobre una sola EC2 en AWS y dos contenedores en Docker local. La UI se publica únicamente desde `rabbitmq1` en `http://localhost:15672`.
>
> **Advertencia:** la UI permite publicar, purgar y eliminar. Usa nombres y datos sintéticos (`idEstudiante=999999`, `idCursoAsignatura=999999`). No elimines `intercambio-notificaciones`, `siga.dlx.direct`, `user.topic.exchange` ni las colas de negocio. No purgues una DLQ con fallos reales sin revisar antes sus mensajes.
>
> **Ruta corta para una demo:** 1.2 → 2.2 → 4 → 6.1 → 5 → 7.1 → 7.2. La prueba 7.3 (outbox) es el cierre avanzado.

## 0. Preparación

### 0.1 Levantar el stack

Desde la raíz del repositorio:

```bash
docker compose up -d
docker compose ps
```

Si es la primera ejecución y las imágenes no existen, usa `docker compose up -d --build`. Espera a que estén `healthy` los dos nodos RabbitMQ, `mariadb-notificaciones`, `ms-notificaciones`, `ms-notas`, `ms-evaluaciones`, `ms-asistencias` y `ms-reportes`. Los microservicios JVM pueden tardar cerca de 100 segundos en arrancar.

Si el stack ya estaba arriba, basta con verificar:

```bash
docker compose ps rabbitmq1 rabbitmq2 ms-notificaciones
```

Si Docker Desktop no responde o el comando `docker` queda colgado, sigue el diagnóstico de [`testing-login.md`](testing-login.md#41-si-docker-desktop-no-responde).

### 0.2 Abrir la interfaz

1. Abre `http://localhost:15672`.
2. Inicia sesión con `RABBITMQ_USER` y `RABBITMQ_PASS` definidos en `.env`.
3. No copies la contraseña, el hash ni la cookie de Erlang en capturas o evidencias.
4. En AWS la UI se publica por Caddy con HTTPS; no se expone el puerto `15672` directamente. Ver sección 7.6.
5. Los comandos SQL de esta guía usan `DB_USER` y `DB_PASS`. Expórtalos en la shell desde `.env` antes de ejecutarlos; no los escribas en el documento ni en las capturas.

### 0.3 Datos sintéticos

Usa siempre identificadores de prueba y un `idEvento` único por ejecución:

| Campo | Valor sugerido |
|---|---|
| `idEstudiante` | `999999` |
| `idCursoAsignatura` | `999999` |
| `idNota` | `990001` |
| `idEvaluacion` | `990001` |
| `idAsistencia` | `999001` |
| `idEvento` | `manual-rabbit-<tipo>-<fecha>-<secuencia>` |

El `idEvento` es la clave de idempotencia del consumidor. Si repites una prueba con el mismo `idEvento`, el mensaje se confirma con ACK pero no se inserta una segunda notificación.

### 0.4 Reglas de evidencia

- Guarda capturas de la UI y salidas resumidas de comandos en `docs/evidencias/<ID>/` si vas a registrar la prueba.
- No incluyas usuarios, tokens, cookies, passwords, correos ni datos académicos reales.
- Para cada prueba registra: fecha/hora, entorno, acción, resultado esperado, resultado obtenido y resultado (`OK`/`FALLA`).
- Conserva los fallos; no los borres. Si corriges y repites, guarda una segunda ejecución.

## 1. Topología y preflight

### 1.1 Flujo de notificaciones

Este es el flujo principal de la guía: outbox transaccional de notas/evaluaciones/asistencias/riesgo → exchange topic → cola → `ms-notificaciones` → ACK/NACK → DLQ.

| Exchange | Tipo | Durable | Uso |
|---|---|---|---|
| `intercambio-notificaciones` | `topic` | Sí | Enrutar eventos académicos por routing key |
| `siga.dlx.direct` | `direct` | Sí | Recibir los mensajes rechazados y enrutarlos a cada DLQ |

| Cola principal | Binding | DLQ | Consumidor |
|---|---|---|---|
| `cola-notificaciones-notas` | `nota.*` | `cola-notificaciones-notas.dlq` | `ms-notificaciones` |
| `cola-notificaciones-evaluaciones` | `evaluacion.*` | `cola-notificaciones-evaluaciones.dlq` | `ms-notificaciones` |
| `cola-notificaciones-asistencias` | `asistencia.*` | `cola-notificaciones-asistencias.dlq` | `ms-notificaciones` |
| `cola-notificaciones-riesgo-inasistencia` | `riesgo.inasistencia` | `cola-notificaciones-riesgo-inasistencia.dlq` | `ms-notificaciones` |
| `cola-notificaciones-riesgo-rendimiento` | `riesgo.rendimiento` | `cola-notificaciones-riesgo-rendimiento.dlq` | `ms-notificaciones` |
| `cola-notificaciones-cambio-estado` | `riesgo.estado-academico` | `cola-notificaciones-cambio-estado.dlq` | `ms-notificaciones` |

Las seis colas principales y sus seis DLQ son `classic` durables. Las colas principales declaran:

```text
x-dead-letter-exchange    = siga.dlx.direct
x-dead-letter-routing-key = <nombre-de-su-dlq>
```

Las DLQ no tienen consumidor en este flujo: los mensajes quedan disponibles para inspección. Cada DLQ está enlazada a `siga.dlx.direct` usando su propio nombre como routing key.

> **Nota:** el flujo de registro de usuarios declara además `user.topic.exchange` y seis colas (`user.azure.sync.queue`, `ms.estudiantes.queue`, `ms.docentes.queue`, `ms.apoderados.queue`, `user.registration.status.queue`, `user.credentials.notify.queue`) con sus DLQ. Varias de esas DLQ tienen consumidores que procesan el fallo; no las uses para observar mensajes “estacionados”. Esta guía se concentra en las notificaciones académicas.

### 1.2 Preflight en la UI

1. Abre `Overview`.
2. Verifica que aparezcan los dos nodos:
   - `rabbit@rabbitmq1`
   - `rabbit@rabbitmq2`
3. Comprueba que no haya alarmas de memoria, disco ni partición de red.
4. Abre `Exchanges` y verifica:
   - `intercambio-notificaciones`: tipo `topic`, feature `D` (durable).
   - `siga.dlx.direct`: tipo `direct`, feature `D`.
5. Abre `Queues` y filtra por `cola-notificaciones`.
   - Deben aparecer las 6 colas principales y las 6 DLQ de la tabla anterior.
   - En las principales: `Type=classic`, `Consumers=1`, `State=running`.
   - En las DLQ: `Consumers=0`, `State=running`.
6. Abre una cola principal y revisa:
   - Pestaña `Overview`: `Node`, `Type`, `Durability`, `Arguments` con `x-dead-letter-exchange` y `x-dead-letter-routing-key`.
   - Pestaña `Bindings`: exchange y routing key correctos.
   - Pestaña `Consumers`: un consumidor de `ms-notificaciones`.

> El total de colas del broker puede ser 24 si todo el stack está arriba (12 de notificaciones y 12 de registro). Para esta guía solo importan las 12 de notificaciones. Si ves menos, revisa qué servicio no arrancó; no declares colas a mano para “arreglarlo”.

### 1.3 Preflight por CLI (apoyo)

```bash
docker exec rabbitmq1 rabbitmqctl cluster_status
docker exec rabbitmq1 rabbitmqctl list_exchanges name type durable
docker exec rabbitmq1 rabbitmqctl list_queues name type messages_ready messages_unacknowledged consumers
docker exec rabbitmq1 rabbitmqctl list_bindings source_name destination_name routing_key
docker exec rabbitmq1 rabbitmqctl list_consumers
```

Resultado esperado:

- `Running Nodes` contiene `rabbit@rabbitmq1` y `rabbit@rabbitmq2`.
- `intercambio-notificaciones` es `topic` y durable; `siga.dlx.direct` es `direct` y durable.
- Las seis colas principales tienen `consumers=1`; sus DLQ tienen `consumers=0`.
- `messages_ready` y `messages_unacknowledged` en `0` si el sistema está en reposo.

### 1.4 Admin (solo lectura)

1. Abre `Admin` → `Users`.
   - Verifica que exista el usuario definido en `RABBITMQ_USER` y que tenga el tag `administrator`.
   - No cambies la contraseña ni los permisos durante la prueba.
2. Abre `Admin` → `Policies`.
   - En RabbitMQ 4.x las colas `classic` no se replican; no agregues políticas `ha-*` esperando un espejo.
   - No agregues políticas que cambien `x-dead-letter-*`, TTL o límites de las colas de negocio.
3. Abre `Admin` → `Limits` y `Feature flags`.
   - No modifiques límites ni feature flags en una prueba funcional.

**Resultado esperado:** el usuario administrador existe y la topología declarada no depende de políticas; si ves alguna policy, revísala antes de modificarla. Los cambios de `Admin` quedan fuera del alcance de esta guía.

## 2. Publicar un evento válido

### 2.1 Formulario de publicación

1. Abre `Exchanges` → `intercambio-notificaciones`.
2. Despliega `Publish message`.
3. Completa:
   - `Routing key`: la clave del evento.
   - `Properties` → `Delivery mode`: `2` (persistent).
   - `Properties` → `Content type`: `application/json`.
   - `Headers`: vacío o `{}`.
   - `Payload`: JSON del evento.
4. Haz clic en `Publish message`.
5. No agregues el header `__TypeId__`. El listener tipado infiere el DTO desde la firma del método; un `__TypeId__` con una clase propia puede ser rechazado por las trusted packages del conversor.

### 2.2 Nota válida

**Ruta:** `Exchanges` → `intercambio-notificaciones` → `Publish message`.

- `Routing key`: `nota.creada`
- `Delivery mode`: `2`
- `Content type`: `application/json`

```json
{
  "idNota": 990001,
  "idEstudiante": 999999,
  "idEvaluacion": 990001,
  "puntaje": 6.5,
  "accion": "CREADA",
  "fechaHora": "2026-11-30T12:00:00",
  "idEvento": "manual-rabbit-nota-20261130-01",
  "nombreEvaluacion": "PRUEBA MANUAL",
  "nombreAsignatura": "ASIGNATURA PRUEBA"
}
```

**Resultado esperado:**

- `cola-notificaciones-notas` recibe el mensaje.
- `Consumers` sigue en `1`; `Ready` y `Unacked` vuelven a `0` después del ACK.
- En `docker logs --tail 100 ms-notificaciones` aparecen líneas similares a:

```text
Evento de nota recibido idEvento=manual-rabbit-nota-20261130-01 id=990001
Mensaje confirmado con ACK en cola=cola-notificaciones-notas deliveryTag=...
```

- Opcional en la base: se inserta una fila `tipo=NOTA`, `tipo_destino=ESTUDIANTE`, `id_destino=999999`.

### 2.3 Evaluación válida

- `Routing key`: `evaluacion.creada`
- Cola esperada: `cola-notificaciones-evaluaciones`

```json
{
  "idEvaluacion": 990001,
  "nombre": "PRUEBA MANUAL",
  "tipo": "SUMATIVA",
  "ponderacion": 20.0,
  "idCursoAsignatura": 999999,
  "accion": "CREADA",
  "fechaHora": "2026-11-30T12:05:00",
  "idEvento": "manual-rabbit-evaluacion-20261130-01",
  "nombreAsignatura": "ASIGNATURA PRUEBA"
}
```

**Resultado esperado:** ACK y fila `tipo=EVALUACION`, `tipo_destino=CURSO_ASIGNATURA`, `id_destino=999999`.

### 2.4 Asistencia válida

- `Routing key`: `asistencia.registrada`
- Cola esperada: `cola-notificaciones-asistencias`

```json
{
  "idAsistencia": 999001,
  "idEstudiante": 999999,
  "idCursoAsignatura": 999999,
  "fecha": "2026-11-30",
  "estado": "AUSENTE",
  "justificacion": null,
  "accion": "REGISTRADA",
  "porcentajeInasistencia": 65.0,
  "superaUmbralInasistencia": true,
  "fechaHora": "2026-11-30T12:10:00",
  "idEvento": "manual-rabbit-asistencia-20261130-01",
  "nombreAsignatura": "ASIGNATURA PRUEBA"
}
```

**Resultado esperado:** ACK y fila `tipo=ASISTENCIA`, `tipo_destino=ESTUDIANTE`, `id_destino=999999`. El resumen debe incluir `Inasistencia mensual: 65%` cuando `superaUmbralInasistencia` es `true`.

### 2.5 Riesgo de inasistencia

- `Routing key`: `riesgo.inasistencia`
- Cola esperada: `cola-notificaciones-riesgo-inasistencia`

```json
{
  "idEstudiante": 999999,
  "idCursoAsignatura": 999999,
  "nivelRiesgo": "PREVENTIVO",
  "tipoRiesgo": "INASISTENCIA",
  "porcentajeInasistencia": 65.0,
  "motivo": "PRUEBA MANUAL DE RIESGO",
  "timestamp": "2026-11-30T12:15:00",
  "idEvento": "manual-rabbit-riesgo-inasistencia-20261130-01",
  "correlationId": "manual-corr-20261130-01"
}
```

### 2.6 Riesgo de rendimiento

- `Routing key`: `riesgo.rendimiento`
- Cola esperada: `cola-notificaciones-riesgo-rendimiento`

```json
{
  "idEstudiante": 999999,
  "idCursoAsignatura": 999999,
  "nivelRiesgo": "CRITICO",
  "tipoRiesgo": "BAJO_RENDIMIENTO",
  "promedio": 4.2,
  "evaluacionesInsuficientes": 2,
  "motivo": "PRUEBA MANUAL DE RIESGO",
  "timestamp": "2026-11-30T12:20:00",
  "idEvento": "manual-rabbit-riesgo-rendimiento-20261130-01",
  "correlationId": "manual-corr-20261130-02"
}
```

### 2.7 Cambio de estado académico

- `Routing key`: `riesgo.estado-academico`
- Cola esperada: `cola-notificaciones-cambio-estado`

```json
{
  "idEstudiante": 999999,
  "idCursoAsignatura": 999999,
  "estadoAnterior": "NORMAL",
  "estadoNuevo": "CRITICO",
  "motivo": "PRUEBA MANUAL DE CAMBIO DE ESTADO",
  "timestamp": "2026-11-30T12:25:00",
  "idEvento": "manual-rabbit-cambio-estado-20261130-01",
  "correlationId": "manual-corr-20261130-03"
}
```

Las tres alertas de riesgo se persisten como `tipo=RIESGO`, `tipo_destino=ESTUDIANTE` e `id_destino=999999`; `accion` toma el `nivelRiesgo` (`PREVENTIVO`/`CRITICO`).

### 2.8 Verificar los seis consumos

Después de publicar los seis eventos válidos:

```bash
docker exec rabbitmq1 rabbitmqctl list_queues name messages_ready messages_unacknowledged consumers
docker logs --tail 200 ms-notificaciones
```

Resultado esperado:

- Las seis colas principales vuelven a `messages_ready=0` y `messages_unacknowledged=0`.
- `consumers=1` en cada principal.
- No aumentan las DLQ.
- Los logs muestran `Mensaje confirmado con ACK` para cada cola.

### 2.9 Verificación opcional en MariaDB

La notificación se persiste en `siga_notificaciones_db`. El `id_evento` guardado es un UUID v3 derivado del `idEvento`; por eso conviene buscar por `id_destino`.

```bash
# Bash
docker exec -e MYSQL_PWD="$DB_PASS" mariadb-notificaciones \
  mariadb -u"$DB_USER" -D siga_notificaciones_db \
  -e "SELECT id, tipo, accion, tipo_destino, id_destino, titulo, fecha_hora
      FROM notificaciones
      WHERE id_destino = 999999
      ORDER BY id DESC;"
```

```powershell
# PowerShell
docker exec -e "MYSQL_PWD=$env:DB_PASS" mariadb-notificaciones `
  mariadb -u$env:DB_USER -D siga_notificaciones_db `
  -e "SELECT id, tipo, accion, tipo_destino, id_destino, titulo, fecha_hora FROM notificaciones WHERE id_destino = 999999 ORDER BY id DESC;"
```

No es necesario ejecutar SQL para aprobar la prueba de mensajería; la UI y los logs son la evidencia principal. **En AWS**, cambia el contenedor `mariadb-notificaciones` por `siga-mariadb`; la base sigue siendo `siga_notificaciones_db`.

## 3. Idempotencia

1. Usa una nota con `nombreAsignatura` único, por ejemplo `IDEMPOTENCIA-20261130`.
2. Publica el evento dos veces con el **mismo** `idEvento` y el mismo payload.
3. Verifica que ambos mensajes reciben ACK y que la cola queda en `0`.
4. Consulta la base:

```sql
SELECT COUNT(*) AS total
FROM notificaciones
WHERE id_destino = 999999
  AND titulo LIKE '%IDEMPOTENCIA-20261130%';
```

**Resultado esperado:** `total = 1`. El segundo mensaje se procesa y se confirma, pero `insertarSiNuevo` no inserta una segunda fila.

**Señal de fallo:** si `total = 2`, revisa que el `idEvento` sea exactamente el mismo; la deduplicación se basa en ese valor.

## 4. Consumidor caído: los mensajes quedan almacenados

Esta prueba demuestra que una cola durable conserva los mensajes mientras el consumidor no está disponible.

1. Detén el consumidor:

   ```bash
   docker compose stop ms-notificaciones
   ```

2. En `Queues`, verifica que las seis colas principales pasan a `Consumers=0`.
3. Publica tres notas válidas con `idEvento` distintos.
4. Verifica:
   - `cola-notificaciones-notas`: `Ready=3`, `Unacked=0`, `Consumers=0`.
   - Las demás colas permanecen en `0`.
5. Inicia el consumidor:

   ```bash
   docker compose start ms-notificaciones
   ```

6. Espera a que el contenedor esté `healthy` y a que la UI muestre `Consumers=1`.
7. Verifica que `Ready` baja a `0` y que aparecen tres ACK en los logs.

**Resultado esperado:** los tres mensajes se procesan después del reinicio, sin pérdida. Es la demostración de `store-and-forward` de una cola durable con mensajes persistentes.

> Si la UI muestra `Unacked` momentáneamente, es normal: el consumidor ya recibió los mensajes y está confirmando. Lo importante es que al final `Ready=0` y `Unacked=0`.

## 5. Cierre forzado de una conexión

Esta prueba demuestra la recuperación automática de la conexión AMQP, no la replicación de mensajes.

1. Abre `Queues` → `cola-notificaciones-notas` → pestaña `Consumers`.
2. Localiza el consumidor de `ms-notificaciones`.
3. Haz clic en el enlace del `Channel` del consumidor. Eso abre el detalle del canal.
4. Desde el canal, abre la `Connection`.
5. Pulsa `Close connection` y confirma.

> Si el enlace del canal no está disponible, obtén la IP del contenedor con `docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' ms-notificaciones` y búscala en `Connections` → `From client`.
6. Vuelve a `Queues` y observa:
   - `Consumers` puede bajar brevemente a `0`.
   - En pocos segundos debe volver a `1`.
7. Publica una nota válida y confirma que se consume.

**Resultado esperado:** el contenedor de `ms-notificaciones` reconecta solo y vuelve a consumir. Si no ocurre:

```bash
docker logs --tail 100 ms-notificaciones
docker compose restart ms-notificaciones
```

Revisa también `SPRING_RABBITMQ_ADDRESSES` en el compose (`rabbitmq1:5672,rabbitmq2:5672`).

> Si cierras la conexión mientras hay un mensaje `Unacked`, RabbitMQ lo devuelve a `Ready` y lo entrega de nuevo. La idempotencia por `idEvento` evita duplicar la notificación.

## 6. Errores y DLQ

### 6.1 Evento inválido: falta `idEstudiante`

**Ruta:** `Exchanges` → `intercambio-notificaciones` → `Publish message`.

- `Routing key`: `nota.creada`
- `Delivery mode`: `2`
- `Content type`: `application/json`
- Payload sin `idEstudiante`:

```json
{
  "idNota": 990002,
  "idEvaluacion": 990002,
  "puntaje": 5.0,
  "accion": "CREADA",
  "fechaHora": "2026-11-30T12:30:00",
  "idEvento": "manual-rabbit-error-permanente-20261130-01",
  "nombreEvaluacion": "ERROR PERMANENTE",
  "nombreAsignatura": "ASIGNATURA PRUEBA"
}
```

**Resultado esperado:**

- `cola-notificaciones-notas` drena el mensaje (`Ready=0`).
- `cola-notificaciones-notas.dlq` aumenta en `1`.
- En los logs aparece el NACK, sin reintentos:

```text
Evento de nota recibido idEvento=manual-rabbit-error-permanente-20261130-01 id=990002
Mensaje rechazado con NACK hacia la DLQ en cola=cola-notificaciones-notas deliveryTag=... motivo=Evento de nota sin idEstudiante (idEvento=manual-rabbit-error-permanente-20261130-01).
```

- No se crea una fila en `notificaciones`.

**Inspección de la DLQ:**

1. `Queues` → `cola-notificaciones-notas.dlq`.
2. Abre `Get messages`.
3. Selecciona `Ack message requeue true` (o la opción equivalente que mantenga el mensaje) para leer sin eliminar.
4. Pulsa `Get messages`.
5. Abre el mensaje y revisa `Headers`.

Debes ver un header `x-death` similar a:

```json
[
  {
    "count": 1,
    "reason": "rejected",
    "queue": "cola-notificaciones-notas",
    "exchange": "intercambio-notificaciones",
    "routing-keys": ["nota.creada"]
  }
]
```

También pueden aparecer `x-first-death-reason`, `x-first-death-queue` y `x-first-death-exchange`.

### 6.2 JSON malformado

- `Routing key`: `nota.creada`
- `Content type`: `application/json`
- Payload:

```text
{esto no es json}
```

**Resultado esperado:**

- El mensaje no llega al método del listener; falla la conversión.
- `cola-notificaciones-notas.dlq` aumenta en `1`.
- Los logs de `ms-notificaciones` muestran una excepción de conversión (`MessageConversionException`, `ListenerExecutionFailedException` o equivalente).
- No hay bucle de reintentos ni mensajes `Unacked` permanentes.

**Inspección:** igual que en 6.1. El payload original se conserva en la DLQ y `x-death.reason` debe ser `rejected`.

> Si el mensaje se queda en la cola principal, revisa que `ms-notificaciones` esté consumiendo. Si desaparece sin ir a la DLQ, revisa los argumentos de la cola y el binding de la DLQ.

### 6.3 Dependencia transitoria caída: MariaDB

1. Detén la base de notificaciones:

   ```bash
   docker compose stop mariadb-notificaciones
   ```

2. Publica una nota válida con un `idEvento` nuevo.
3. Observa los logs:

   ```bash
   docker logs -f ms-notificaciones
   ```

   Deberías ver reintentos y luego:

```text
Se agotaron los reintentos de mensajería: ...
Mensaje rechazado con NACK hacia la DLQ en cola=cola-notificaciones-notas deliveryTag=... motivo=reintentos agotados
```

4. Verifica en la UI:
   - La cola principal queda en `0` (o `Unacked` durante los reintentos).
   - La DLQ aumenta en `1`.
   - No se inserta la notificación.
5. Reinicia la base:

   ```bash
   docker compose start mariadb-notificaciones
   ```

6. Espera a que `ms-notificaciones` vuelva a estar `healthy`.
7. Publica una nueva nota válida con otro `idEvento`.

**Resultado esperado:** la nueva nota recibe ACK y se persiste. La prueba demuestra que un fallo transitorio no deja el consumidor bloqueado y que la DLQ conserva el evento fallido.

**Reintentos:** `ConfirmadorMensajes` usa `RetryTemplate` con 3 intentos en memoria y backoff exponencial inicial de 1 segundo (1s, 2s, máximo 5s). Por eso la DLQ recibe un solo mensaje con `x-death.count=1`; los reintentos no son redeliveries de RabbitMQ.

**Replay opcional:** puedes leer el payload de la DLQ con `Ack message requeue true`, volver a publicarlo en `intercambio-notificaciones` con la routing key original y verificar la inserción. Después, elimina el mensaje de prueba de la DLQ. Si la notificación original se reprocesa más tarde, la idempotencia evita duplicados.

### 6.4 Routing key sin binding

- `Routing key`: `sin.ruta` (no coincide con ningún binding)
- Payload válido o de prueba.

**Resultado esperado:**

- La UI confirma la publicación.
- Ninguna cola aumenta `Ready`.
- El mensaje se descarta porque el exchange no encontró una cola destino.

Esto no es un fallo del broker: es un error de enrutamiento. En la aplicación, `RabbitTemplate` usa `mandatory=true` y publisher returns; el dispatcher del outbox marca el evento como fallido tras agotar sus reintentos y registra el motivo en `notification_event_outbox.ultimo_error`. La UI no muestra ese “returned message”; para verlo hay que revisar la base o los logs del productor.

### 6.5 Rechazo manual desde la UI: comprobar la DLX

Esta prueba comprueba la dead-letter exchange sin depender de un error de la aplicación. Solo usa mensajes sintéticos.

> Antes de empezar, verifica que `cola-notificaciones-notas` esté vacía (`Ready=0`). Si hay mensajes reales, no ejecutes esta prueba sobre la cola de negocio; usa una cola temporal con su propia DLX.

1. Detén el consumidor para que el mensaje quede en la cola principal:

   ```bash
   docker compose stop ms-notificaciones
   ```

2. Publica una nota válida en `nota.creada` con un `idEvento` de prueba.
3. Verifica en la cola `cola-notificaciones-notas`: `Ready=1`, `Consumers=0`.
4. Abre `Get messages`, selecciona `Reject message requeue false` (o la opción equivalente que rechace sin reencolar) y recupera ese mensaje.
5. Verifica:
   - La cola principal vuelve a `Ready=0`.
   - `cola-notificaciones-notas.dlq` aumenta en `1`.
   - El mensaje de la DLQ conserva `x-death` con `reason=rejected`.
6. Inicia de nuevo el consumidor:

   ```bash
   docker compose start ms-notificaciones
   ```

**Resultado esperado:** el rechazo sin requeue activa la DLX de la cola y el mensaje aparece en su DLQ. Esto demuestra el mecanismo de aislamiento del broker, independiente de `ConfirmadorMensajes`.

> No uses esta opción para inspeccionar una DLQ: `Reject requeue false` mueve o elimina el mensaje. Para leer sin perderlo, usa `Ack message requeue true`.

### 6.6 Catálogo de errores frecuentes

| Síntoma | Causa probable | Dónde mirar | Acción |
|---|---|---|---|
| `Consumers=0` en una cola principal | Servicio detenido, unhealthy o sin conexión | `docker compose ps`, logs de `ms-notificaciones` | Iniciar/reiniciar el servicio; revisar `SPRING_RABBITMQ_ADDRESSES` |
| `Ready` crece y no baja | Consumidor caído o más lento que el productor | UI `Queues`, logs | Revisar consumidor; no purgar si hay mensajes reales |
| `Unacked` crece | Consumidor recibió pero no confirma; dependencia lenta/caída | UI `Unacked`, logs, base | Revisar MariaDB/Feign; cerrar la conexión para requeue si quedó bloqueado |
| DLQ crece | Evento inválido, JSON malformado o reintentos agotados | UI DLQ, `x-death`, logs | Corregir payload o dependencia; reprocesar de forma controlada |
| Cola en `State=down` | El nodo que aloja la cola está caído | `Overview`, `rabbitmqctl cluster_status` | Recuperar el nodo; con classic queues no hay failover de la cola |
| `404 NOT_FOUND` en logs del consumidor | La cola no existe o el proceso de la cola está en crash loop | `docker logs rabbitmq1`, `list_queues` | Revisar volumen/permisos; reiniciar el nodo; no crear la cola a mano con argumentos distintos |
| `PRECONDITION_FAILED` al declarar | Cola existente con argumentos distintos | UI o logs del servicio | No cambiar argumentos de una cola existente; usar una cola temporal o alinear la configuración |
| `401`/login fallido en la UI | Credenciales incorrectas o usuario sin permisos | `.env`, `Admin` → `Users` | Usar las credenciales del broker; no pegar secretos en la evidencia |
| Outbox en `FALLIDO` | Broker caído, exchange/routing key inexistente o error de publicación | `notification_event_outbox` | Corregir la causa y reencolar el evento |
| La UI no abre | `rabbitmq1` caído; el puerto no está publicado | `docker compose ps rabbitmq1` | Iniciar el nodo; en AWS revisar Caddy |

## 7. Tolerancia a fallos

### 7.1 Persistencia tras reinicio de `rabbitmq1`

Esta prueba demuestra que una cola durable con un mensaje persistente sobrevive al reinicio del proceso del broker en el mismo volumen.

1. Crea una cola temporal:
   - `Queues` → `Add a new queue`.
   - `Name`: `siga.prueba.rabbitmq.persistencia`.
   - `Type`: `Classic`.
   - `Durability`: `Durable`.
   - Sin argumentos.
2. Abre la cola y verifica en `Overview` que `Node` sea `rabbit@rabbitmq1`.
   - Si aparece `rabbit@rabbitmq2`, reinicia `rabbitmq2` en el paso 5 en lugar de `rabbitmq1`; la UI seguirá disponible.
3. En la misma cola, usa `Publish message`:
   - `Delivery mode`: `2`.
   - `Content type`: `text/plain` o `application/json`.
   - Payload: `persistencia-manual-20261130`.
4. Verifica `Ready=1`.
5. Detén el nodo de forma ordenada:

   ```bash
   docker compose stop --timeout 60 rabbitmq1
   ```

6. Inicia el nodo:

   ```bash
   docker compose start rabbitmq1
   ```

7. Espera a que `docker compose ps rabbitmq1` muestre `healthy` y abre de nuevo la UI.
8. Verifica que la cola temporal sigue existiendo y que `Ready=1`.
9. Abre el mensaje con `Get messages` → `Ack message requeue true` (o la opción equivalente que mantenga el mensaje) y comprueba el payload.
10. Elimina la cola temporal al terminar (con el mensaje dentro o purgándolo antes).

**Resultado esperado:** el mensaje sobrevive al reinicio del broker. Esto requiere que la cola sea durable y el mensaje persistente (`delivery_mode=2`); un mensaje transitorio se perdería.

**Qué no demuestra:** no demuestra replicación a otro nodo ni supervivencia a la pérdida del volumen/EBS o del host. Las colas son `classic` y viven en un solo nodo.

### 7.2 Caída y rejoin de `rabbitmq2`

Antes de empezar, revisa en la UI el `Node` de las seis colas principales. Si todas están en `rabbit@rabbitmq1`, detener `rabbitmq2` no interrumpe el flujo de notificaciones. Si alguna está en `rabbitmq2`, esa cola quedará `down`; eso es el límite de las colas classic, no un failover.

1. Verifica el clúster:

   ```bash
   docker exec rabbitmq1 rabbitmqctl cluster_status
   ```

2. Detén el segundo nodo:

   ```bash
   docker compose stop rabbitmq2
   ```

3. En `Overview`, observa que el clúster queda con un nodo activo. El nodo detenido puede desaparecer de la vista o aparecer como no disponible.
4. Confirma con CLI:

   ```bash
   docker exec rabbitmq1 rabbitmqctl cluster_status
   ```

   `Running Nodes` debe contener solo `rabbit@rabbitmq1`.
5. Publica una nota válida y verifica que se consume con normalidad.
6. Inicia el nodo:

   ```bash
   docker compose start rabbitmq2
   ```

7. Espera unos segundos y verifica:
   - `Overview` vuelve a mostrar dos nodos.
   - `rabbitmqctl cluster_status` incluye `rabbit@rabbitmq2` en `Running Nodes`.
   - No hay alarmas ni partición de red.

**Resultado esperado:** el servicio sigue funcionando con un nodo y el segundo se reincorpora al clúster. La UI no se cae porque está publicada desde `rabbitmq1`.

**Qué no demuestra:** si una cola classic estaba alojada en `rabbitmq2`, no se mueve automáticamente a `rabbitmq1`; queda no disponible hasta que el nodo vuelva. Para alta disponibilidad de datos se necesitan quorum queues y al menos tres nodos, fuera de la configuración actual.

### 7.3 Outbox con ambos brokers caídos

Esta es la prueba más fuerte de tolerancia a fallos del productor: el cambio de dominio y el evento se guardan en la misma transacción; si RabbitMQ no está, el evento queda pendiente y se publica cuando el broker vuelve.

> **Solo local.** No detengas ambos nodos en AWS ni en un entorno compartido. Esta prueba requiere una ventana controlada y datos sintéticos.

**Prerrequisitos:** `ms-notas` arriba, con `siga.notificaciones.outbox.enabled=true` (valor por defecto en `application.yaml`). La tabla `notification_event_outbox` existe en `siga_notas_db`.

1. Detén ambos brokers:

   ```bash
   docker compose stop rabbitmq1 rabbitmq2
   ```

2. Inserta un evento pendiente en el outbox. La variante SQL sirve para una prueba controlada; para un E2E completo, crea la nota por la API autenticada en lugar de insertar la fila.

   **Bash:**

   ```bash
   docker exec -i -e MYSQL_PWD="$DB_PASS" mariadb-notas \
     mariadb -u"$DB_USER" -D siga_notas_db <<'SQL'
   INSERT INTO notification_event_outbox
     (id_evento, intercambio, clave, tipo_payload, payload, estado, intentos, proximo_intento, creado_en)
   VALUES
     ('manual-outbox-20261130-01', 'intercambio-notificaciones', 'nota.creada', 'EventoNota',
      '{"idNota":990099,"idEstudiante":999999,"idEvaluacion":990099,"puntaje":6.0,"accion":"CREADA","fechaHora":"2026-11-30T13:00:00","idEvento":"manual-outbox-20261130-01","nombreEvaluacion":"PRUEBA OUTBOX","nombreAsignatura":"ASIGNATURA PRUEBA"}',
      'PENDIENTE', 0, NOW(6), NOW(6));
   SQL
   ```

   **PowerShell:**

   ```powershell
   $sql = @'
   INSERT INTO notification_event_outbox
     (id_evento, intercambio, clave, tipo_payload, payload, estado, intentos, proximo_intento, creado_en)
   VALUES
     ('manual-outbox-20261130-01', 'intercambio-notificaciones', 'nota.creada', 'EventoNota',
      '{"idNota":990099,"idEstudiante":999999,"idEvaluacion":990099,"puntaje":6.0,"accion":"CREADA","fechaHora":"2026-11-30T13:00:00","idEvento":"manual-outbox-20261130-01","nombreEvaluacion":"PRUEBA OUTBOX","nombreAsignatura":"ASIGNATURA PRUEBA"}',
      'PENDIENTE', 0, NOW(6), NOW(6));
   '@
   $sql | docker exec -i -e "MYSQL_PWD=$env:DB_PASS" mariadb-notas mariadb -u$env:DB_USER -D siga_notas_db
   ```

3. Espera 10-30 segundos (o hasta que los logs de `ms-notas` muestren el fallo de conexión) y consulta el estado:

   ```sql
   SELECT id_evento, estado, intentos, ultimo_error, proximo_intento, enviado_en
   FROM notification_event_outbox
   WHERE id_evento = 'manual-outbox-20261130-01';
   ```

   **Resultado esperado:** `estado=PENDIENTE`, `intentos>=1` y un `ultimo_error` relacionado con la conexión a RabbitMQ. Los logs de `ms-notas` muestran fallos de publicación.

4. Inicia los brokers:

   ```bash
   docker compose start rabbitmq1 rabbitmq2
   ```

5. Espera a que ambos estén `healthy`. El dispatcher se ejecuta cada segundo y reintenta cuando vence `proximo_intento`; según el backoff, puede tardar hasta 1-2 minutos. Si se agotan los 8 intentos antes de que vuelvan los brokers, el evento queda `FALLIDO` y hay que reencolarlo.
6. Vuelve a consultar el outbox.
   - **Resultado esperado:** `estado=ENVIADO`, `enviado_en` con fecha/hora y `ultimo_error=NULL`.
7. En la UI, verifica que `cola-notificaciones-notas` recibió y consumió el mensaje; en la base, que existe la fila de notificación con `id_destino=999999`.

**Si el outbox queda en `FALLIDO`:** ocurrió tras 8 intentos. Corrige la causa y reencola:

```sql
UPDATE notification_event_outbox
SET estado = 'PENDIENTE', intentos = 0, proximo_intento = NOW(6), ultimo_error = NULL
WHERE id_evento = 'manual-outbox-20261130-01';
```

**Qué demuestra:** el request de negocio no depende de RabbitMQ; el evento se conserva en la base y se publica después. **Qué no demuestra:** no hay entrega mientras el broker está caído; la entrega es diferida, no instantánea.

### 7.4 Reinicio de `rabbitmq1` y reconexión de servicios

Después de la prueba 7.1, o como prueba independiente:

1. Publica una nota válida para confirmar que el flujo está sano.
2. Detén `rabbitmq1` con `--timeout 60`.
3. Mientras está caído, la UI no responde. Puedes verificar el clúster con `docker exec rabbitmq2 rabbitmqctl cluster_status`; los servicios pueden reconectar a `rabbitmq2` o quedar a la espera, y los logs muestran intentos de conexión.
4. Inicia `rabbitmq1` y espera a que esté `healthy`.
5. Abre la UI y verifica:
   - Ambos nodos en `Overview`.
   - `Consumers=1` en las colas principales.
   - Publica otra nota válida y confirma el ACK.
6. Si los consumidores no vuelven, reinicia `ms-notificaciones`:

   ```bash
   docker compose restart ms-notificaciones
   ```

**Resultado esperado:** los servicios reconectan y el flujo sigue. Si un consumidor quedó conectado a `rabbitmq2`, puede seguir operando porque el clúster enruta internamente; las colas siguen alojadas en su nodo original.

### 7.5 Qué demuestra y qué no demuestra este clúster

| Prueba | Sí demuestra | No demuestra |
|---|---|---|
| Consumidor caído | Cola durable conserva mensajes y los entrega al volver | replicación entre nodos |
| Cierre de conexión | El cliente AMQP reconecta y RabbitMQ reentrega lo no confirmado | Que el broker sobreviva a pérdida de host |
| Reinicio de `rabbitmq1` | Mensajes persistentes sobreviven al reinicio del proceso usando el mismo volumen | Failover automático de la cola a otro nodo |
| Caída de `rabbitmq2` | El clúster sigue y el nodo se reincorpora | Alta disponibilidad de colas alojadas en el nodo caído |
| Outbox con brokers caídos | El productor conserva el evento y lo publica después | Entrega durante la caída |
| DLQ | Los errores permanentes y los reintentos agotados quedan aislados | Recuperación automática del mensaje desde la DLQ |

La limitación principal es de infraestructura: los dos nodos comparten una sola EC2 y las colas son `classic`. La guía no debe presentar esta configuración como alta disponibilidad ante falla del host o de la zona.

### 7.6 Adaptación a AWS (`https://52-54-139-252.sslip.io`)

Sí, la guía sirve en AWS, pero cambian la URL y el lugar donde ejecutas los comandos. El panel se publica por Caddy en el puerto 443 y hace reverse proxy a `rabbitmq1:15672`; no uses `http://localhost:15672` en AWS.

Para la EIP de ejemplo `52.54.139.252`:

- **URL del panel:** `https://52-54-139-252.sslip.io` (la raíz `/`; no hay un path `/rabbitmq`).
- **Login:** usuario y password de RabbitMQ. No hay Basic Auth de Caddy en este host; el único login es el del broker.
- El hostname se deriva de la EIP actual: si la EIP cambia, también cambia el nombre (`<eip-con-guiones>.sslip.io`).
- Caddy llega a `rabbitmq1:15672` por la red de Compose. El puerto `15672` está publicado solo en `127.0.0.1` de la EC2 y no se abre en el Security Group; el público es `443`.
- Si el panel no abre, revisa en la EC2:
  - `docker compose --env-file .env ps caddy rabbitmq1`
  - `docker compose --env-file .env logs caddy`
  - Que el certificado Let's Encrypt se haya emitido y que `rabbitmq1` esté `healthy`.
- Si `rabbitmq1` está caído, el panel no está disponible aunque `rabbitmq2` siga arriba.

**Acceso a la EC2 para comandos y SQL:**

```bash
ssh -i vockey.pem ubuntu@52.54.139.252
cd /home/ubuntu/siga
docker compose --env-file .env ps
```

**Equivalencias local → AWS:**

| En local | En AWS |
|---|---|
| `http://localhost:15672` | `https://52-54-139-252.sslip.io` |
| `docker compose up -d` | No lo ejecutes para esta guía; el CD ya despliega. Usa `docker compose --env-file .env ps` |
| `docker compose stop ms-notificaciones` | Igual, pero dentro de `/home/ubuntu/siga` y con `--env-file .env` |
| `docker logs ms-notificaciones` | Igual, por SSH a la EC2 |
| `docker exec mariadb-notificaciones ...` | `docker exec siga-mariadb ... -D siga_notificaciones_db` |
| `docker exec mariadb-notas ...` | `docker exec siga-mariadb ... -D siga_notas_db` |
| `docker exec rabbitmq1 rabbitmqctl ...` | Igual, por SSH a la EC2 |
| `.env` local | `/home/ubuntu/siga/.env`; el secreto de GitHub se llama `RABBITMQ_PASSWORD`, pero en la EC2 se escribe como `RABBITMQ_PASS` |

> En AWS hay **un solo contenedor MariaDB** (`siga-mariadb`) con las 11 bases lógicas. No existe `mariadb-notificaciones` ni `mariadb-notas`; cambia solo el contenedor y conserva el nombre de la base (`siga_notificaciones_db`, `siga_notas_db`).

**Pruebas que debes adaptar o evitar en AWS:**

- **6.3 (MariaDB caída):** no detengas `siga-mariadb` en una demo normal; es la base compartida por todo el stack. Hazlo solo en una ventana de mantenimiento o ejecuta esta prueba en local. Para AWS, usa los errores permanentes, el consumidor caído y el reinicio del broker como evidencia de tolerancia.
- **7.3 (outbox con ambos brokers caídos):** ya está marcada como **solo local**. No detengas los dos nodos en AWS.
- **7.1 y 7.2 (reinicio de nodo/broker):** se pueden hacer en AWS en una ventana coordinada. Usa `docker compose --env-file .env stop --timeout 60 rabbitmq1`; el compose de AWS declara `stop_grace_period: 60s`. Mientras `rabbitmq1` está caído, el panel no responde; verifica el clúster con `docker exec rabbitmq2 rabbitmqctl cluster_status`.
- **Pruebas de UI (1, 2, 4, 5, 6.1, 6.2, 6.4, 6.5, 7.1, 7.2, 7.4, 8):** son las mismas; solo cambia la URL. Para evidencia, captura la barra de direcciones HTTPS y oculta credenciales.
- **Volumen EBS:** es compartido por los datos de los dos nodos. La prueba 7.1 demuestra persistencia en ese volumen, no redundancia de almacenamiento.
- **No detengas la EC2** ni ambos nodos a la vez; la instancia es un único dominio de falla.

## 8. Errores de topología en la UI

Esta sección prueba errores de declaración sin tocar las colas de negocio.

### 8.1 Cola duplicada con argumentos distintos

1. Crea una cola temporal `siga.prueba.rabbitmq.topologia`, `Classic`, `Durable`, sin argumentos.
2. Intenta crear otra vez la misma cola con un argumento distinto, por ejemplo `x-message-ttl=60000`, o con `Durability=Transient`.
3. La UI debe rechazar la operación con un error similar a:

```text
PRECONDITION_FAILED - inequivalent arg 'x-message-ttl' for queue 'siga.prueba.rabbitmq.topologia' in vhost '/'
```

4. Verifica que la cola original sigue existiendo y conserva sus argumentos.
5. Elimina la cola temporal al terminar.

**Resultado esperado:** el broker protege la definición existente. No intentes “corregir” una cola de negocio cambiando sus argumentos; si la topología debe cambiar, coordina el borrado y la redeclaración.

### 8.2 Purge y delete sobre una cola temporal

1. Publica dos mensajes en `siga.prueba.rabbitmq.topologia`.
2. Usa `Purge messages` y confirma; verifica `Ready=0`.
3. Publica otro mensaje y usa `Delete queue`; confirma que la cola desaparece.
4. No repitas esto sobre `cola-notificaciones-*` ni sobre las DLQ reales.

**Resultado esperado:** la UI advierte que la operación es destructiva. `Purge` borra los mensajes listos; `Delete` borra la cola y sus mensajes. No hay undo.

## 9. Evidencia

### 9.1 Capturas mínimas

| Prueba | Captura sugerida |
|---|---|
| Preflight | `Overview` con los dos nodos y `Queues` filtrado por `cola-notificaciones` |
| Vista de cola | `Overview` con `Node`, `Type`, `Durability` y `Arguments`; `Bindings`; `Consumers` |
| Publicación válida | Formulario `Publish message` y cola con `Ready=0`/`Consumers=1` |
| Consumidor caído | Cola con `Ready=3`/`Consumers=0` y luego `Ready=0`/`Consumers=1` |
| Conexión | `Consumers` antes/después del cierre y log de reconexión |
| DLQ | Mensaje en la DLQ y headers `x-death` |
| Persistencia | Cola temporal con `Ready=1` antes y después del reinicio |
| Clúster | `Overview` con dos nodos y salida de `cluster_status` antes/después |
| Outbox | Consulta SQL `PENDIENTE` → `ENVIADO` y cola drenada |

### 9.2 Comandos de apoyo

```bash
docker compose ps
docker exec rabbitmq1 rabbitmqctl cluster_status
docker exec rabbitmq1 rabbitmqctl list_queues name type messages_ready messages_unacknowledged consumers
docker exec rabbitmq1 rabbitmqctl list_bindings source_name destination_name routing_key
docker exec rabbitmq1 rabbitmqctl list_consumers
docker logs --since 10m ms-notificaciones
docker logs --since 10m ms-notas
```

No guardes la salida completa si contiene datos personales o credenciales. Resume y conserva solo lo necesario.

## 10. Limpieza

1. Inicia cualquier servicio que hayas detenido:

   ```bash
   docker compose start ms-notificaciones mariadb-notificaciones rabbitmq1 rabbitmq2
   ```

   En AWS, reemplaza `mariadb-notificaciones` por `siga-mariadb` o inicia solo los servicios que detuviste.

2. Purga únicamente los mensajes de prueba de las DLQ. Si la DLQ contiene fallos reales, no la purgues: identifica el `idEvento` de prueba y elimina solo ese mensaje con `Get messages` y la opción de rechazo sin requeue.
3. Elimina las colas temporales `siga.prueba.rabbitmq.persistencia` y `siga.prueba.rabbitmq.topologia`.
4. Elimina las notificaciones sintéticas (usa el mismo patrón `docker exec ... mariadb ...` de la sección 2.9; en AWS el contenedor es `siga-mariadb`):

   ```sql
   DELETE FROM notificaciones WHERE id_destino = 999999;
   ```

5. Elimina los eventos de outbox de prueba:

   ```sql
   DELETE FROM notification_event_outbox WHERE id_evento LIKE 'manual-%';
   ```

6. Verifica el estado final:
   - Las seis colas principales con `Ready=0`, `Unacked=0`, `Consumers=1`.
   - Las seis DLQ de notificaciones con `Consumers=0` y sin mensajes de prueba.
   - `cluster_status` con los dos nodos en `Running Nodes`.
   - Sin alarmas en `Overview`.
   - `docker compose ps` sin contenedores caídos por la prueba.

## 11. Checklist

| # | Prueba | Resultado esperado | OK |
|---|---|---|---|
| 1 | Login en la Management UI | Panel abre con credenciales del broker |  |
| 2 | Overview | `rabbit@rabbitmq1` y `rabbit@rabbitmq2` activos |  |
| 3 | Topología | 6 colas principales + 6 DLQ de notificaciones, exchanges correctos |  |
| 4 | Consumidores | 1 en cada cola principal; 0 en las DLQ de notificaciones |  |
| 5 | Nota válida | ACK; `Ready=0`; fila `NOTA` |  |
| 6 | Evaluación válida | ACK; cola de evaluaciones drenada |  |
| 7 | Asistencia válida | ACK; resumen con porcentaje de inasistencia |  |
| 8 | Riesgo de inasistencia | ACK; cola `riesgo-inasistencia` drenada |  |
| 9 | Riesgo de rendimiento | ACK; cola `riesgo-rendimiento` drenada |  |
| 10 | Cambio de estado | ACK; cola `cambio-estado` drenada |  |
| 11 | Idempotencia | Dos publicaciones con el mismo `idEvento` dejan 1 fila |  |
| 12 | Consumidor caído | `Ready=3` con `Consumers=0`; al volver, `Ready=0` |  |
| 13 | Cierre de conexión | Consumidores 0 → 1 y nuevo mensaje consumido |  |
| 14 | Evento inválido | NACK inmediato y DLQ con `x-death` |  |
| 15 | JSON malformado | DLQ por error de conversión, sin loop |  |
| 16 | MariaDB caída | 3 intentos y DLQ; nueva publicación funciona al recuperar |  |
| 17 | Routing key sin binding | Ninguna cola crece; mensaje descartado |  |
| 18 | DLX manual | `Reject requeue false` mueve el mensaje a la DLQ con `x-death` |  |
| 19 | Persistencia | Mensaje durable sobrevive al reinicio del nodo que aloja la cola |  |
| 20 | Nodo caído | `rabbitmq2` se detiene y se reincorpora sin tumbar la UI |  |
| 21 | Outbox | `PENDIENTE` → `ENVIADO` al volver los brokers |  |
| 22 | Limpieza | Colas de prueba eliminadas; DLQ de prueba purgadas; sin datos sintéticos |  |

## Referencias

- [`docs/microservicios/core-share.md`](microservicios/core-share.md) — topología compartida, `ConfirmadorMensajes` y outbox.
- [`docs/microservicios/ms-notificaciones.md`](microservicios/ms-notificaciones.md) — consumidores, idempotencia y bandeja.
- [`docs/backend.md`](backend.md) — visión de los dos flujos RabbitMQ.
- [`docs/registro-pruebas.md`](registro-pruebas.md) — bitácora de pruebas y diagnóstico de colas.
- [`docs/pruebas-manuales-kafka-ui.md`](pruebas-manuales-kafka-ui.md) — guía equivalente para Kafka UI y DLT.
- [`docs/testing-login.md`](testing-login.md) — diagnóstico de Docker y login.
- [`infra/terraform/README.md`](../infra/terraform/README.md) — clúster RabbitMQ en AWS, EBS y panel por Caddy.
