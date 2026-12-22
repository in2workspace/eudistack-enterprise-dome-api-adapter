-- Antes de todo — Comprobar que el tenant destino no tiene reintentos en el adaptador.
--
--   psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=<tenant> -f empty_target.sql
--
-- Por ejemplo, -v tenant=dome o -v tenant=dome-dev2.
--
-- Solo lee: cuenta las filas de dome_adapter.procedure_retry de ese tenant (solo de ese: el
-- adaptador atiende varios tenants). Para migrar, debe ser 0. Si no lo es, la migración se
-- detiene y se investiga de dónde salen esas filas antes de seguir: este script no borra nada.

-- EUD-392: un solo adaptador atiende varios tenants; se cuentan las filas de uno (tenant_id).
\if :{?tenant}
\else
DO $$ BEGIN RAISE EXCEPTION 'Falta -v tenant=<tenant> (por ejemplo, dome)'; END $$;
\endif

\echo '== Reintentos del tenant en el destino: 0 para migrar. Si no, detener la migración e investigar'
SELECT COUNT(*) AS count
  FROM dome_adapter.procedure_retry
 WHERE tenant_id = :'tenant';

\echo '== Por estado (vacío si no hay ninguno)'
SELECT status, COUNT(*) AS count
  FROM dome_adapter.procedure_retry
 WHERE tenant_id = :'tenant'
 GROUP BY status
 ORDER BY status;
