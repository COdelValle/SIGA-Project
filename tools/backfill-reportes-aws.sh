#!/usr/bin/env bash
# Reconstruye las proyecciones de reportes en AWS desde las tablas fuente.
# Uso en la EC2:
#   bash backfill-reportes-aws.sh [ruta-sql]
#
# Requisitos: docker compose detenido para ms-reportes; el SQL vive junto a este
# script. Se respalda siga_reportes_db antes de reemplazar sus proyecciones.
set -euo pipefail

SQL_FILE="${1:-/home/ubuntu/siga/backfill-reportes-aws.sql}"
CONTAINER="${MARIADB_CONTAINER:-siga-mariadb}"
APP_DIR="${APP_DIR:-/home/ubuntu/siga}"
BACKUP_ROOT="${BACKUP_ROOT:-/home/ubuntu/siga-data/backups}"
ENV_FILE="${ENV_FILE:-$APP_DIR/.env}"

if [ -f "$ENV_FILE" ]; then
  set -a
  # shellcheck disable=SC1090
  . "$ENV_FILE"
  set +a
fi

if [ ! -f "$SQL_FILE" ]; then
  echo "No existe el SQL: $SQL_FILE" >&2
  exit 1
fi

PW=$(docker exec "$CONTAINER" printenv MARIADB_ROOT_PASSWORD)
STAMP=$(date +%Y%m%d-%H%M%S)
BACKUP_DIR="$BACKUP_ROOT/pre-backfill-$STAMP"
mkdir -p "$BACKUP_DIR"

echo "== Respaldo de siga_reportes_db =="
docker exec -e MYSQL_PWD="$PW" "$CONTAINER" \
  mariadb-dump -uroot --single-transaction --skip-lock-tables siga_reportes_db \
  > "$BACKUP_DIR/siga_reportes_db.sql"

echo "== Deteniendo ms-reportes =="
docker stop ms-reportes >/dev/null
restaurar() {
  echo "== Iniciando ms-reportes =="
  docker start ms-reportes >/dev/null || true
}
trap restaurar EXIT

echo "== Reconstruyendo proyecciones =="
docker exec -i -e MYSQL_PWD="$PW" "$CONTAINER" mariadb -uroot < "$SQL_FILE"

echo "== Verificacion =="
docker exec -e MYSQL_PWD="$PW" "$CONTAINER" mariadb -uroot -N -B -e "
SELECT 'proyecciones_asistencia', COUNT(*) FROM siga_reportes_db.proyecciones_asistencia
UNION ALL SELECT 'proyecciones_rendimiento', COUNT(*) FROM siga_reportes_db.proyecciones_rendimiento
UNION ALL SELECT 'evaluaciones_con_proyeccion_inactiva', COUNT(*)
FROM siga_reportes_db.proyecciones_rendimiento p
JOIN siga_evaluaciones_db.evaluaciones e ON e.id = p.id_evaluacion
WHERE e.active = FALSE;
"

echo "Backfill completado. Respaldo: $BACKUP_DIR"
