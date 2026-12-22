-- Rollback — Borrar del destino las filas que migró 03_migrate.sql (y solo esas).
--
--   psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=<tenant> -f 05_rollback.sql
--
-- Usa migration_procedure_retry.migrated: no ejecutar 06_drop_staging.sql antes.
-- Lo que el adaptador ya haya entregado o notificado no se deshace: borrar la fila solo
-- evita que siga reintentándola. Las filas que el adaptador creó por su cuenta no se tocan.

-- EUD-392: un solo adaptador atiende varios tenants; las filas se migran a uno (tenant_id).
\if :{?tenant}
\else
DO $$ BEGIN RAISE EXCEPTION 'Falta -v tenant=<tenant> (por ejemplo, dome o dome-dev2)'; END $$;
\endif

-- migrated debe ser de este tenant. Con otro (o con filas sin tenant, de una ejecución anterior a la
-- columna), se detiene sin tocar nada: borrar con el tenant equivocado no borraría nada, y antes vaciaba
-- además el registro que permite deshacerlo.
SELECT EXISTS (SELECT 1 FROM migration_procedure_retry.migrated
                WHERE tenant_id IS DISTINCT FROM :'tenant') AS other_tenant \gset
\if :other_tenant
DO $$ BEGIN RAISE EXCEPTION 'migration_procedure_retry.migrated tiene filas de otro tenant o sin tenant: comprueba -v tenant'; END $$;
\endif

BEGIN;

-- Solo salen del registro las filas que se han borrado de verdad: si algo falla o no coincide,
-- el registro sigue ahí y el rollback se puede repetir.
WITH deleted AS (
    DELETE FROM dome_adapter.procedure_retry t
     USING migration_procedure_retry.migrated m
     WHERE t.id = m.id
       AND t.tenant_id = :'tenant'
       AND m.tenant_id = :'tenant'
    RETURNING t.id
)
DELETE FROM migration_procedure_retry.migrated m
 USING deleted d
 WHERE m.id = d.id;

COMMIT;

SELECT COUNT(*) AS still_in_migrated FROM migration_procedure_retry.migrated;

SELECT COUNT(*) AS still_in_target
  FROM dome_adapter.procedure_retry t
  JOIN migration_procedure_retry.procedure_retry_old o ON o.id = t.id;
