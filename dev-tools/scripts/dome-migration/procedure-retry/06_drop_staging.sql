-- Paso final — Borrar el staging, cuando la migración está validada y ya no hará falta
-- el rollback (05_rollback.sql depende de él).
--
--   psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -f 06_drop_staging.sql

DROP SCHEMA IF EXISTS migration_procedure_retry CASCADE;
