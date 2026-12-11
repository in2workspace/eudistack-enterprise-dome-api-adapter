-- Antes de todo — Comprobar que el tenant destino no tiene reintentos en el adaptador y,
-- si lo que hay son pruebas descartables, borrarlos.
--
--   psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=dome-dev2 -f empty_target.sql
--   psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=dome-dev2 -v confirm=yes -f empty_target.sql
--
-- Sin confirm solo cuenta: debe ser 0 para migrar. Con confirm=yes borra, en una
-- transacción, las filas de dome_adapter.procedure_retry de ese tenant (solo de ese:
-- el adaptador atiende varios tenants). No toca el staging de la migración.
--
-- Solo para pruebas descartables, nunca en un tenant con datos reales.

-- EUD-392: un solo adaptador atiende varios tenants; las filas se borran de uno (tenant_id).
\if :{?tenant}
\else
DO $$ BEGIN RAISE EXCEPTION 'Falta -v tenant=<tenant> (por ejemplo, dome-dev2)'; END $$;
\endif

\echo '== Reintentos del tenant en el destino: 0 para migrar'
SELECT status, COUNT(*) AS count
  FROM dome_adapter.procedure_retry
 WHERE tenant_id = :'tenant'
 GROUP BY status
 ORDER BY status;

\if :{?confirm}
\if :confirm
BEGIN;

DELETE FROM dome_adapter.procedure_retry WHERE tenant_id = :'tenant';

COMMIT;

\echo '== Después de vaciar: 0'
SELECT COUNT(*) AS count FROM dome_adapter.procedure_retry WHERE tenant_id = :'tenant';
\endif
\else
\echo 'Solo recuento. Para vaciar (pruebas descartables): -v confirm=yes'
\endif
