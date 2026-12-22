-- Paso 5 — Reconciliar staging y destino (solo lectura). Ejecutar justo después de
-- 03_migrate.sql, antes de que el adaptador reintente nada (cambiaría estados e intentos).
--
--   psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=<tenant> -f 04_reconcile.sql
--
-- 1. Por estado: origen, migradas y omitidas.
-- 2. Diferencias en las filas migradas: debe ser 0.

-- EUD-392: un solo adaptador atiende varios tenants; las filas se migran a uno (tenant_id).
\if :{?tenant}
\else
DO $$ BEGIN RAISE EXCEPTION 'Falta -v tenant=<tenant> (por ejemplo, dome o dome-dev2)'; END $$;
\endif

-- 1. Por estado
SELECT o.status,
       COUNT(*)                                   AS source,
       COUNT(m.id)                                AS migrated,
       COUNT(*) - COUNT(m.id)                     AS not_migrated
  FROM migration_procedure_retry.procedure_retry_old o
  LEFT JOIN migration_procedure_retry.migrated m ON m.id = o.id
 GROUP BY o.status
 ORDER BY o.status;

-- 2. Filas migradas que no coinciden con el origen
SELECT COUNT(*) AS mismatches
  FROM migration_procedure_retry.procedure_retry_old o
  JOIN migration_procedure_retry.migrated m ON m.id = o.id
  LEFT JOIN dome_adapter.procedure_retry t ON t.id = o.id
 WHERE t.id IS NULL
    OR t.tenant_id        IS DISTINCT FROM :'tenant'
    OR t.credential_id    IS DISTINCT FROM o.credential_id
    OR t.action_type      IS DISTINCT FROM o.action_type
    OR t.status           IS DISTINCT FROM o.status
    OR t.attempt_count    IS DISTINCT FROM o.attempt_count
    OR t.last_attempt_at  IS DISTINCT FROM o.last_attempt_at
    OR t.first_failure_at IS DISTINCT FROM o.first_failure_at
    OR t.payload          IS DISTINCT FROM o.payload;
