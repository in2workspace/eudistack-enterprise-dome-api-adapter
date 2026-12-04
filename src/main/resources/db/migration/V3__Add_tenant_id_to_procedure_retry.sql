-- EUD-392 P-14: one adapter instance serves several DOME environments (tenants). The retries of
-- each tenant are kept apart by tenant_id. Existing rows belong to the tenant the instance served
-- until now (placeholder legacy_tenant = APP_LEGACY_TENANT, default dome).
--
-- Rollback to an image older than 0.1.0 (P-15) must keep working, so this migration only adds:
--   * the default stays, so the old INSERT (without tenant_id) still gets a tenant;
--   * the old unique key (credential_id, action_type) stays, because the old image upserts with
--     ON CONFLICT (credential_id, action_type) and PostgreSQL rejects that statement when no
--     unique key matches those exact columns. credential_id is a UUID of the Issuer, so the old
--     key does not get in the way between tenants.
-- A later migration drops the old key and the default once the rollback window is closed.

ALTER TABLE dome_adapter.procedure_retry
    ADD COLUMN IF NOT EXISTS tenant_id TEXT NOT NULL DEFAULT '${legacy_tenant}';

ALTER TABLE dome_adapter.procedure_retry
    ADD CONSTRAINT uk_procedure_retry_tenant_credential_action
        UNIQUE (tenant_id, credential_id, action_type);

CREATE INDEX IF NOT EXISTS idx_procedure_retry_tenant_status
    ON dome_adapter.procedure_retry (tenant_id, status);

COMMENT ON COLUMN dome_adapter.procedure_retry.tenant_id IS 'Tenant (DOME environment) whose label delivery is being retried';
