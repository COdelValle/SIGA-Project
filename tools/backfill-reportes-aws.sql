-- Reconstruye las proyecciones de reportes desde las tablas fuente.
-- Pensado para AWS, donde las 11 bases viven en la misma instancia MariaDB.
-- Ejecutar con ms-reportes detenido y con respaldo previo de siga_reportes_db.
-- Es idempotente: elimina las proyecciones derivadas y las vuelve a crear.

START TRANSACTION;

DELETE FROM siga_reportes_db.proyecciones_asistencia;

INSERT INTO siga_reportes_db.proyecciones_asistencia
    (id_estudiante, id_curso_asignatura, id_asistencia, fecha, estado,
     porcentaje_inasistencia, total_registros, total_inasistencias,
     nivel_riesgo, id_evento, correlation_id, actualizado_en)
SELECT
    u.id_estudiante,
    u.id_curso_asignatura,
    u.id,
    u.fecha,
    u.estado,
    COALESCE(m.porcentaje, 0),
    COALESCE(m.total_registros, 0),
    COALESCE(m.total_inasistencias, 0),
    CASE
        WHEN COALESCE(m.porcentaje, 0) > 40 THEN 'CRITICO'
        WHEN COALESCE(m.porcentaje, 0) > 20 THEN 'PREVENTIVO'
        ELSE 'NORMAL'
    END,
    CONCAT('backfill-a-', u.id),
    'backfill-reportes',
    NOW(6)
FROM (
    SELECT a.*,
           ROW_NUMBER() OVER (
               PARTITION BY a.id_estudiante, a.id_curso_asignatura
               ORDER BY a.fecha DESC, a.id DESC
           ) AS rn
    FROM siga_asistencias_db.asistencias a
    WHERE a.active = TRUE
) u
JOIN (
    SELECT
        a.id_estudiante,
        a.id_curso_asignatura,
        YEAR(a.fecha) AS anio,
        MONTH(a.fecha) AS mes,
        COUNT(*) AS total_registros,
        SUM(CASE WHEN a.estado = 'AUSENTE' THEN 1 ELSE 0 END) AS total_inasistencias,
        ROUND(
            SUM(CASE WHEN a.estado = 'AUSENTE' THEN 1 ELSE 0 END) * 100.0 / COUNT(*),
            6
        ) AS porcentaje
    FROM siga_asistencias_db.asistencias a
    WHERE a.active = TRUE
    GROUP BY a.id_estudiante, a.id_curso_asignatura, YEAR(a.fecha), MONTH(a.fecha)
) m
    ON m.id_estudiante = u.id_estudiante
   AND m.id_curso_asignatura = u.id_curso_asignatura
   AND m.anio = YEAR(u.fecha)
   AND m.mes = MONTH(u.fecha)
WHERE u.rn = 1;

DELETE FROM siga_reportes_db.proyecciones_rendimiento;

INSERT INTO siga_reportes_db.proyecciones_rendimiento
    (id_estudiante, id_evaluacion, id_curso_asignatura, id_nota,
     puntaje, promedio, evaluaciones_insuficientes, nivel_riesgo,
     id_evento, correlation_id, actualizado_en)
SELECT
    n.id_estudiante,
    n.id_evaluacion,
    e.id_curso_asignatura,
    n.id,
    n.score,
    agg.promedio,
    agg.evaluaciones_insuficientes,
    CASE
        WHEN agg.evaluaciones_insuficientes >= 2 OR agg.promedio < 4 THEN 'CRITICO'
        WHEN agg.promedio < 5 THEN 'PREVENTIVO'
        ELSE 'NORMAL'
    END,
    CONCAT('backfill-r-', n.id),
    'backfill-reportes',
    NOW(6)
FROM siga_notas_db.notas n
JOIN siga_evaluaciones_db.evaluaciones e
    ON e.id = n.id_evaluacion AND e.active = TRUE
JOIN (
    SELECT
        n2.id_estudiante,
        e2.id_curso_asignatura,
        ROUND(AVG(n2.score), 6) AS promedio,
        SUM(CASE WHEN n2.score < 4 THEN 1 ELSE 0 END) AS evaluaciones_insuficientes
    FROM siga_notas_db.notas n2
    JOIN siga_evaluaciones_db.evaluaciones e2
        ON e2.id = n2.id_evaluacion AND e2.active = TRUE
    WHERE n2.active = TRUE
    GROUP BY n2.id_estudiante, e2.id_curso_asignatura
) agg
    ON agg.id_estudiante = n.id_estudiante
   AND agg.id_curso_asignatura = e.id_curso_asignatura
WHERE n.active = TRUE;

COMMIT;

SELECT 'proyecciones_asistencia' AS tabla, COUNT(*) AS filas
FROM siga_reportes_db.proyecciones_asistencia
UNION ALL
SELECT 'proyecciones_rendimiento', COUNT(*)
FROM siga_reportes_db.proyecciones_rendimiento
UNION ALL
SELECT 'proyecciones_rendimiento_evaluaciones_inactivas', COUNT(*)
FROM siga_reportes_db.proyecciones_rendimiento p
JOIN siga_evaluaciones_db.evaluaciones e ON e.id = p.id_evaluacion
WHERE e.active = FALSE;
