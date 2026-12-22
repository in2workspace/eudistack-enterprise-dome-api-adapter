-- Paso 2 — Crear el staging en la BD del adaptador destino y cargar el CSV.
--
-- Ejecutar contra la BD del adaptador destino (la del adaptador multi-tenant del entorno) desde la
-- carpeta donde está el CSV:
--   psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -f 01_load_staging.sql
--
-- Re-ejecutable: borra y vuelve a crear la tabla de staging. Deriva aquí, una sola vez,
-- el credential_id destino: el adaptador identifica cada reintento por la credencial
-- (payload.credentialId, que el Issuer legacy toma del id de la VC y puede llevar el
-- prefijo urn:uuid:), no por el procedimiento.

BEGIN;

CREATE SCHEMA IF NOT EXISTS migration_procedure_retry;

DROP TABLE IF EXISTS migration_procedure_retry.procedure_retry_old;

CREATE TABLE migration_procedure_retry.procedure_retry_old (
    id               UUID PRIMARY KEY,
    procedure_id     UUID        NOT NULL,
    action_type      VARCHAR(50) NOT NULL,
    status           VARCHAR(20) NOT NULL,
    attempt_count    INTEGER     NOT NULL,
    last_attempt_at  TIMESTAMPTZ,
    first_failure_at TIMESTAMPTZ NOT NULL,
    payload          TEXT,
    -- Derivados
    payload_json     JSONB,
    credential_id    UUID,
    problem          TEXT  -- NULL = migrable; si no, por qué no (02_validate.sql lo lista)
);

\copy migration_procedure_retry.procedure_retry_old (id, procedure_id, action_type, status, attempt_count, last_attempt_at, first_failure_at, payload) FROM 'procedure_retry.csv' WITH CSV HEADER

UPDATE migration_procedure_retry.procedure_retry_old
   SET payload_json = payload::jsonb
 WHERE pg_input_is_valid(payload, 'jsonb');

UPDATE migration_procedure_retry.procedure_retry_old
   SET credential_id = regexp_replace(payload_json ->> 'credentialId', '^urn:uuid:', '', 'i')::uuid
 WHERE pg_input_is_valid(regexp_replace(payload_json ->> 'credentialId', '^urn:uuid:', '', 'i'), 'uuid');

-- Lo que el adaptador no podría procesar (el primer motivo que aplique)
UPDATE migration_procedure_retry.procedure_retry_old o
   SET problem = CASE
       WHEN o.payload_json IS NULL THEN 'payload no es JSON'
       WHEN o.credential_id IS NULL THEN 'credentialId no es un UUID: ' || COALESCE(o.payload_json ->> 'credentialId', '<vacío>')
       WHEN COALESCE(o.payload_json ->> 'responseUri', '') = ''
         OR COALESCE(o.payload_json ->> 'signedCredential', '') = '' THEN 'payload sin responseUri o signedCredential'
       WHEN o.action_type <> 'UPLOAD_LABEL_TO_RESPONSE_URI' THEN 'action_type desconocido: ' || o.action_type
       WHEN o.status NOT IN ('PENDING', 'COMPLETED', 'RETRY_EXHAUSTED') THEN 'status desconocido: ' || o.status
       -- El destino admite una sola fila por credencial y acción
       WHEN EXISTS (SELECT 1 FROM migration_procedure_retry.procedure_retry_old d
                     WHERE d.credential_id = o.credential_id AND d.action_type = o.action_type AND d.id <> o.id)
            THEN 'credencial repetida en el origen'
   END;

COMMIT;

-- Recuento del staging: debe coincidir con el del origen (paso 1).
SELECT status, COUNT(*) AS count
  FROM migration_procedure_retry.procedure_retry_old
 GROUP BY status
 ORDER BY status;
