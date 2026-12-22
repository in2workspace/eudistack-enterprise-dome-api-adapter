-- Paso 3 — Validar el staging antes de migrar (solo lectura).
--
--   psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=<tenant> -f 02_validate.sql
--
-- 1. Filas que no se migrarán y por qué (lo calcula 01_load_staging.sql, más las que ya
--    existen en el destino). Lo esperado es ninguna; si hay, decidir antes si se acepta
--    perderlas.
-- 2. Qué hará el adaptador con lo que sí se migra, en su primera ejecución
--    (runbook, sección 6).

-- EUD-392: un solo adaptador atiende varios tenants; las filas se migran a uno (tenant_id).
\if :{?tenant}
\else
DO $$ BEGIN RAISE EXCEPTION 'Falta -v tenant=<tenant> (por ejemplo, dome o dome-dev2)'; END $$;
\endif

-- 1. Filas que no se migrarán (sin el payload: lleva correos y credenciales)
SELECT o.id, o.procedure_id, o.status, o.first_failure_at,
       COALESCE(o.problem, 'ya existe en el destino') AS problem
  FROM migration_procedure_retry.procedure_retry_old o
 WHERE o.problem IS NOT NULL
    OR EXISTS (SELECT 1 FROM dome_adapter.procedure_retry t
                WHERE t.id = o.id
                   OR (t.tenant_id = :'tenant' AND t.credential_id = o.credential_id AND t.action_type = o.action_type))
 ORDER BY problem, o.first_failure_at;

-- 2. Efecto previsto de lo migrable en la primera ejecución del adaptador
--    reintenta:  se vuelve a entregar; si sale bien, 3 correos (usuario, certificador, marketplace)
--    ... y agota: PENDING con más de 14 días; tras el reintento, si falla, pasa a
--                 RETRY_EXHAUSTED con correos de agotamiento
--    historico:  COMPLETED y RETRY_EXHAUSTED; el adaptador no hace nada con ellos
SELECT CASE
           WHEN o.status = 'PENDING' AND o.first_failure_at < now() - interval '14 days' THEN 'reintenta y agota'
           WHEN o.status = 'PENDING' THEN 'reintenta'
           ELSE 'historico'
       END AS effect,
       COUNT(*) AS count,
       COUNT(DISTINCT o.payload_json ->> 'email') AS distinct_user_emails
  FROM migration_procedure_retry.procedure_retry_old o
 WHERE o.problem IS NULL
   AND NOT EXISTS (SELECT 1 FROM dome_adapter.procedure_retry t
                    WHERE t.id = o.id
                       OR (t.tenant_id = :'tenant' AND t.credential_id = o.credential_id AND t.action_type = o.action_type))
 GROUP BY 1
 ORDER BY 1;
