import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const configPath = resolve(
  root,
  'apps/backend/ms-reportes/src/main/java/cl/siga/msreportes/config/KafkaConsumerConfig.java',
);
const namesPath = resolve(
  root,
  'apps/backend/libs/core-share/src/main/java/cl/siga/coreshare/mensajeria/NombresKafka.java',
);

function fail(message) {
  console.error(`kafka-error-policy: ${message}`);
  process.exit(1);
}

function read(path, label) {
  try {
    return readFileSync(path, 'utf8');
  } catch (error) {
    fail(`no se pudo leer ${label}: ${error.message}`);
  }
}

const source = read(configPath, 'KafkaConsumerConfig.java');
const names = read(namesPath, 'NombresKafka.java');

const missing = [];
for (const token of [
  'DefaultErrorHandler',
  'DeadLetterPublishingRecoverer',
  'FixedBackOff(1_000L, 2L)',
  'setCommitRecovered(true)',
  'setFailIfSendResultIsError(true)',
  'addNotRetryableExceptions',
  'AckMode.RECORD',
]) {
  if (!source.includes(token)) {
    missing.push(token);
  }
}
if (!names.includes('".DLT"') || !names.includes('TOPIC_ASISTENCIAS_DLT')) {
  missing.push('topics .DLT en NombresKafka');
}
if (missing.length > 0) {
  fail(`falta la politica esperada de DLT: ${missing.join(', ')}`);
}
if (source.includes('la politica esperada es log y descarte sin DLQ')) {
  fail('KafkaConsumerConfig conserva la politica antigua sin DLT');
}

console.log(
  'kafka-error-policy: OK (2 reintentos de 1000 ms, DLT .DLT, commit del offset recuperado)',
);
