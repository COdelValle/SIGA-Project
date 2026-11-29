import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '../..');

function fail(message) {
  console.error(`kafka-topic-policy: ${message}`);
  process.exit(1);
}

function read(relativePath) {
  const path = resolve(root, relativePath);
  try {
    return readFileSync(path, 'utf8');
  } catch (error) {
    fail(`no se pudo leer ${relativePath}: ${error.message}`);
  }
}

function requireTokens(label, source, tokens) {
  const missing = tokens.filter((token) => !source.includes(token));
  if (missing.length > 0) {
    fail(`${label} no contiene: ${missing.join(', ')}`);
  }
}

const names = read(
  'apps/backend/libs/core-share/src/main/java/cl/siga/coreshare/mensajeria/NombresKafka.java',
);
requireTokens('NombresKafka.java', names, [
  'siga.academico.asistencias',
  'siga.academico.rendimiento',
  '".DLT"',
  'TOPIC_ASISTENCIAS_DLT',
  'TOPIC_RENDIMIENTO_DLT',
]);

const provisioning = read(
  'apps/backend/ms-kafka-admin/src/main/java/cl/siga/ms_kafka/config/TopicProvisioningConfig.java',
);
requireTokens('TopicProvisioningConfig.java', provisioning, [
  'PARTICIONES = 3',
  'FACTOR_REPLICACION = 3',
  'MIN_IN_SYNC_REPLICAS = 2',
  'CLEANUP_POLICY_DELETE',
  '7776000000',
  '31536000000',
  '134217728',
  'TOPIC_ASISTENCIAS_DLT',
  'TOPIC_RENDIMIENTO_DLT',
]);

const adminConfig = read('apps/backend/ms-kafka-admin/src/main/resources/application.yaml');
requireTokens('ms-kafka-admin/application.yaml', adminConfig, [
  'SIGA_KAFKA_ASISTENCIAS_RETENTION_MS',
  'SIGA_KAFKA_RENDIMIENTO_RETENTION_MS',
  'SIGA_KAFKA_RETENTION_BYTES',
]);

const composeTokens = [
  'KAFKA_MIN_INSYNC_REPLICAS: 2',
  'KAFKA_AUTO_CREATE_TOPICS_ENABLE: "false"',
  'KAFKA_OFFSETS_RETENTION_MINUTES: 10080',
];
for (const composePath of [
  'docker-compose.yml',
  'infra/terraform/templates/docker-compose.yml',
]) {
  requireTokens(composePath, read(composePath), composeTokens);
}

console.log(
  'kafka-topic-policy: OK (4 topics, 3 particiones, RF 3, min ISR 2, retencion 90d/365d, DLT y offsets 7d)',
);
