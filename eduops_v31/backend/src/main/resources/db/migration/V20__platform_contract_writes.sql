ALTER TABLE edu.platform_contract
    ADD COLUMN created_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN creation_key uuid,
    ADD COLUMN request_fingerprint text,
    ADD COLUMN created_at timestamptz,
    ADD COLUMN updated_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN updated_at timestamptz,
    ADD CONSTRAINT platform_contract_creation_uq UNIQUE (created_by, creation_key);

ALTER TABLE edu.platform_contract ALTER COLUMN created_at SET DEFAULT now();

GRANT SELECT (scope_note, report_status, invoice_status, owner_id, version, created_by, creation_key, request_fingerprint)
    ON edu.platform_contract TO edu_app;
GRANT SELECT (active) ON edu.platform_product TO edu_app;
GRANT INSERT (id, organization_id, product_id, business_year, service_name, start_date, end_date, scope_note,
    status, report_status, invoice_status, settlement_status, owner_id, revenue, created_by, creation_key,
    request_fingerprint, updated_by, updated_at) ON edu.platform_contract TO edu_app;
GRANT UPDATE (product_id, business_year, service_name, start_date, end_date, scope_note, status, report_status,
    invoice_status, settlement_status, owner_id, revenue, version, updated_by, updated_at)
    ON edu.platform_contract TO edu_app;
GRANT SELECT (id, active, display_name) ON edu.employee_user TO edu_app;
GRANT SELECT (user_id, role_code) ON edu.user_role TO edu_app;
