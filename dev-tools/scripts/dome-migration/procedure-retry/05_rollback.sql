-- Rollback — Borrar del destino las filas que migró 03_migrate.sql (y solo esas).
--
--   psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -f 05_rollback.sql
--
-- Usa migration_procedure_retry.migrated: no ejecutar 06_drop_staging.sql antes.
-- Lo que el adaptador ya haya entregado o notificado no se deshace: borrar la fila solo
-- evita que siga reintentándola. Las filas que el adaptador creó por su cuenta no se tocan.

BEGIN;

DELETE FROM dome_adapter.procedure_retry t
 USING migration_procedure_retry.migrated m
 WHERE t.id = m.id;

TRUNCATE migration_procedure_retry.migrated;

COMMIT;

SELECT COUNT(*) AS still_in_target
  FROM dome_adapter.procedure_retry t
  JOIN migration_procedure_retry.procedure_retry_old o ON o.id = t.id;
