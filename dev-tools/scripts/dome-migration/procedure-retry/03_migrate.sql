-- Paso 4 — Migrar del staging a dome_adapter.procedure_retry, en una sola transacción.
--
--   psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=<tenant> -f 03_migrate.sql
--   psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=<tenant> -v only_pending=1 -f 03_migrate.sql
--
-- Por defecto migra todas las filas válidas: las PENDING, que el adaptador seguirá
-- reintentando, y las COMPLETED y RETRY_EXHAUSTED como historial. Con only_pending, solo
-- las PENDING.
--
-- Mapeo issuer.procedure_retry -> dome_adapter.procedure_retry:
--   id, action_type, status, attempt_count,
--   last_attempt_at, first_failure_at, payload  -> iguales (first_failure_at se conserva:
--                                                  el plazo de 14 días no se reinicia)
--   procedure_id                                -> no existe en destino; credential_id es
--                                                  payload.credentialId sin urn:uuid:
--   last_error, issued_by                       -> NULL (el Issuer legacy no los guardaba)
--   tenant_id                                   -> el de -v tenant (adaptador 0.1.0 o superior, V3)
--
-- Omite las filas con problema (columna problem, ver 02_validate.sql) y las que ya existen
-- en el destino (mismo id, o misma credencial y acción en el mismo tenant). Registra los id migrados, con
-- su tenant, en migration_procedure_retry.migrated, que usa 05_rollback.sql.

\if :{?only_pending}
\set status_filter '''PENDING'''
\else
\set status_filter '''PENDING'', ''COMPLETED'', ''RETRY_EXHAUSTED'''
\endif

-- EUD-392: un solo adaptador atiende varios tenants; las filas se migran a uno (tenant_id).
\if :{?tenant}
\else
DO $$ BEGIN RAISE EXCEPTION 'Falta -v tenant=<tenant> (por ejemplo, dome o dome-dev2)'; END $$;
\endif

BEGIN;

LOCK TABLE dome_adapter.procedure_retry IN SHARE ROW EXCLUSIVE MODE;

CREATE TABLE IF NOT EXISTS migration_procedure_retry.migrated (
    id          UUID PRIMARY KEY,
    tenant_id   TEXT NOT NULL,
    migrated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- Por si la tabla viene de una ejecución anterior a esta columna.
ALTER TABLE migration_procedure_retry.migrated ADD COLUMN IF NOT EXISTS tenant_id TEXT;

WITH inserted AS (
    INSERT INTO dome_adapter.procedure_retry
        (id, tenant_id, credential_id, action_type, status, attempt_count,
         last_attempt_at, first_failure_at, payload, last_error, issued_by)
    SELECT o.id, :'tenant', o.credential_id, o.action_type, o.status, o.attempt_count,
           o.last_attempt_at, o.first_failure_at, o.payload, NULL, NULL
      FROM migration_procedure_retry.procedure_retry_old o
     WHERE o.problem IS NULL
       AND o.status IN (:status_filter)
     ORDER BY o.first_failure_at, o.id
    ON CONFLICT DO NOTHING
    RETURNING id
)
INSERT INTO migration_procedure_retry.migrated (id, tenant_id)
SELECT id, :'tenant' FROM inserted
ON CONFLICT DO NOTHING;

COMMIT;

SELECT COUNT(*) AS migrated_total FROM migration_procedure_retry.migrated;
