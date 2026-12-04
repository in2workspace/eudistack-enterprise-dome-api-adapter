-- Paso 1 — Exportar los reintentos de entrega de credenciales de etiqueta del Issuer legacy
-- (BD del Issuer de origen, solo lectura).
--
-- Ejecutar contra la BD origen desde la carpeta donde se quiere el CSV, con el
-- planificador de reintentos del Issuer de origen ya parado (runbook, sección 4.1):
--   psql "$SOURCE_DATABASE_URL" -v ON_ERROR_STOP=1 -f 00_export_source.sql
--
-- Genera procedure_retry.csv en el directorio actual. Contiene datos personales
-- (correos) y credenciales firmadas: no se sube al repositorio y se borra al terminar.

\copy (SELECT id, procedure_id, action_type, status, attempt_count, last_attempt_at, first_failure_at, payload FROM issuer.procedure_retry ORDER BY first_failure_at, id) TO 'procedure_retry.csv' WITH CSV HEADER

-- Recuento en origen: el total debe coincidir con las líneas del CSV menos la cabecera.
-- pending_over_14_days: el adaptador los marcará como agotados en su primera ejecución
-- y enviará los correos de agotamiento (runbook, sección 6).
SELECT status,
       COUNT(*) AS count,
       COUNT(*) FILTER (WHERE status = 'PENDING' AND first_failure_at < now() - interval '14 days') AS pending_over_14_days,
       MIN(first_failure_at) AS first_failure_min,
       MAX(first_failure_at) AS first_failure_max
  FROM issuer.procedure_retry
 GROUP BY status
 ORDER BY status;
