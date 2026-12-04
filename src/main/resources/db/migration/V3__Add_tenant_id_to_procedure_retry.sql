-- EUD-392 P-14: one adapter instance serves several DOME environments (tenants). The retries of
-- each tenant are kept apart by tenant_id. Existing rows belong to the tenant the instance served
-- until now (placeholder legacy_tenant = APP_LEGACY_TENANT, default dome). The default stays so an
-- image without this column can still insert rows during a rollback (P-15).

ALTER TABLE dome_adapter.procedure_retry
    ADD COLUMN IF NOT EXISTS tenant_id TEXT NOT NULL DEFAULT '${legacy_tenant}';

ALTER TABLE dome_adapter.procedure_retry
    DROP CONSTRAINT IF EXISTS uk_procedure_retry_credential_action;

ALTER TABLE dome_adapter.procedure_retry
    ADD CONSTRAINT uk_procedure_retry_tenant_credential_action
        UNIQUE (tenant_id, credential_id, action_type);

CREATE INDEX IF NOT EXISTS idx_procedure_retry_tenant_status
    ON dome_adapter.procedure_retry (tenant_id, status);

COMMENT ON COLUMN dome_adapter.procedure_retry.tenant_id IS 'Tenant (DOME environment) whose label delivery is being retried';
