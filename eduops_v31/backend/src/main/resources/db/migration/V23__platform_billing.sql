ALTER TABLE edu.invoice
    ADD COLUMN created_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN creation_key uuid,
    ADD COLUMN request_fingerprint text,
    ADD COLUMN created_at timestamptz,
    ADD CONSTRAINT invoice_creation_key_uq UNIQUE (created_by, creation_key);

ALTER TABLE edu.receipt
    ADD COLUMN created_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN creation_key uuid,
    ADD COLUMN request_fingerprint text,
    ADD COLUMN created_at timestamptz,
    ADD CONSTRAINT receipt_creation_key_uq UNIQUE (created_by, creation_key);

ALTER TABLE edu.invoice ALTER COLUMN created_at SET DEFAULT now();
ALTER TABLE edu.receipt ALTER COLUMN created_at SET DEFAULT now();

CREATE INDEX invoice_platform_contract_idx ON edu.invoice (platform_contract_id, issued_on DESC);
CREATE INDEX receipt_allocation_invoice_idx ON edu.receipt_allocation (invoice_id);
CREATE INDEX receipt_reversal_idx ON edu.receipt (reversed_receipt_id) WHERE reversed_receipt_id IS NOT NULL;

INSERT INTO edu.role_permission (role_code, resource, action)
VALUES ('SUPER_ADMIN', 'PLATFORM_BILLING', 'CREATE'), ('ADMIN', 'PLATFORM_BILLING', 'CREATE'),
    ('FINANCE', 'PLATFORM_BILLING', 'CREATE')
ON CONFLICT DO NOTHING;

GRANT SELECT (id, platform_contract_id, invoice_no, issued_on, due_date, amount, status,
    created_by, creation_key, request_fingerprint) ON edu.invoice TO edu_app;
GRANT INSERT (id, platform_contract_id, invoice_no, issued_on, due_date, amount, status,
    created_by, creation_key, request_fingerprint) ON edu.invoice TO edu_app;
GRANT SELECT (id, amount, received_at, reference_no, status, reversed_receipt_id,
    created_by, creation_key, request_fingerprint) ON edu.receipt TO edu_app;
GRANT INSERT (id, amount, received_at, reference_no, status, created_by, creation_key, request_fingerprint)
    ON edu.receipt TO edu_app;
GRANT SELECT, INSERT ON edu.receipt_allocation TO edu_app;
