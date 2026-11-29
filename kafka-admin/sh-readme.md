# Cómo usar en consola

No requiere JWT: son comandos de consola dentro del contenedor `kafka-1`, no endpoints del microservicio.

## Administración de topics

**Crear un topic**

```bash
./kafka-admin.sh create siga.academico.asistencias 3 3
```

- Topic: `siga.academico.asistencias`.
- Particiones: 3.
- Factor de replicación: 3.

**Listar topics**

```bash
./kafka-admin.sh list
```

Deben aparecer los cuatro topics de negocio:

- `siga.academico.asistencias`
- `siga.academico.asistencias.DLT`
- `siga.academico.rendimiento`
- `siga.academico.rendimiento.DLT`

**Describir un topic**

```bash
./kafka-admin.sh describe siga.academico.asistencias
./kafka-admin.sh describe siga.academico.asistencias.DLT
```

| Objeto | Descripción |
|---|---|
| Partition | Número de partición |
| Leader | Broker que lidera la partición |
| Replicas | Brokers que almacenan la réplica |
| Isr | Réplicas sincronizadas |

## Políticas de retención

La política vigente se declara en `TopicProvisioningConfig`:

| Topic | Retención | `cleanup.policy` | Bytes por partición |
|---|---:|---|---:|
| `siga.academico.asistencias` | 90 días | `delete` | 128 MiB |
| `siga.academico.asistencias.DLT` | 90 días | `delete` | 128 MiB |
| `siga.academico.rendimiento` | 365 días | `delete` | 128 MiB |
| `siga.academico.rendimiento.DLT` | 365 días | `delete` | 128 MiB |

**Cambiar retención por tiempo**

```bash
./kafka-admin.sh retention siga.academico.asistencias 7776000000
```

**Cambiar retención por tiempo y tamaño**

```bash
./kafka-admin.sh retention siga.academico.asistencias 7776000000 134217728
```

**Consultar configuración**

```bash
./kafka-admin.sh config siga.academico.asistencias
./kafka-admin.sh config siga.academico.asistencias.DLT
```

## Configuración de brokers

```bash
./kafka-admin.sh brokers
```

Consulta directa de todos los topics:

```bash
docker exec kafka-1 kafka-topics \
  --bootstrap-server kafka-1:29092,kafka-2:29092,kafka-3:29092 \
  --describe
```

## Consumer groups

**Listar grupos**

```bash
./kafka-admin.sh groups
```

**Inspeccionar un grupo**

```bash
./kafka-admin.sh group siga-reportes-asistencias
./kafka-admin.sh group siga-reportes-rendimiento
```

### Offsets

**Offset más antiguo disponible**

```bash
./kafka-admin.sh offsets siga.academico.asistencias earliest
```

**Último offset**

```bash
./kafka-admin.sh offsets siga.academico.asistencias latest
```

**Offsets del DLT**

```bash
./kafka-admin.sh offsets siga.academico.asistencias.DLT earliest
```

### Lag

**Consultar todos los grupos**

```bash
./kafka-admin.sh lag
```

**Consultar un grupo específico**

```bash
./kafka-admin.sh lag siga-reportes-asistencias
```

| Objeto | Respuesta |
|---|---|
| CURRENT-OFFSET | Último offset confirmado por el consumidor |
| LOG-END-OFFSET | Último offset disponible en el broker |
| LAG | Diferencia entre ambos |

Interpretación:

- **LAG = 0:** el consumidor está al día.
- **LAG > 0:** existen mensajes pendientes de consumir.
- **LAG creciente:** puede existir un consumidor lento, detenido o con capacidad insuficiente.

## Inspeccionar mensajes del DLT

```bash
docker exec kafka-1 kafka-console-consumer \
  --bootstrap-server kafka-1:29092 \
  --topic siga.academico.asistencias.DLT \
  --from-beginning --max-messages 1 \
  --property print.key=true \
  --property print.headers=true
```

Los headers `kafka_dlt-original-topic`, `kafka_dlt-original-partition`,
`kafka_dlt-original-offset` y `kafka_dlt-exception-*` identifican el registro original y
la causa. Para un fallo de deserialización, el valor puede ser nulo o conservarse como
bytes/base64 y el dato/causa original queda en los headers de excepción.

## Guía completa en Kafka UI

La recorrida paso a paso de dashboard, brokers, topics, mensajes, consumer groups,
settings, estadísticas y DLT está en
[`../docs/pruebas-manuales-kafka-ui.md`](../docs/pruebas-manuales-kafka-ui.md).
