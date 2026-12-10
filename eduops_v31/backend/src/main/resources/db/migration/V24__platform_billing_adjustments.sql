CREATE TABLE edu.platform_invoice_adjustment (
    original_id uuid PRIMARY KEY REFERENCES edu.invoice(id),
    replacement_id uuid UNIQUE REFERENCES edu.invoice(id),
    reason text NOT NULL CHECK (length(btrim(reason)) BETWEEN 1 AND 300),
    actor_id uuid NOT NULL REFERENCES edu.employee_user(id),
    request_key uuid NOT NULL,
    fingerprint text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (actor_id, request_key),
    CHECK (original_id IS DISTINCT FROM replacement_id)
);

CREATE TABLE edu.platform_receipt_adjustment (
    original_id uuid PRIMARY KEY REFERENCES edu.receipt(id),
    reversal_id uuid NOT NULL UNIQUE REFERENCES edu.receipt(id),
    replacement_id uuid UNIQUE REFERENCES edu.receipt(id),
    reason text NOT NULL CHECK (length(btrim(reason)) BETWEEN 1 AND 300),
    actor_id uuid NOT NULL REFERENCES edu.employee_user(id),
    request_key uuid NOT NULL,
    fingerprint text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (actor_id, request_key),
    CHECK (original_id <> reversal_id AND original_id IS DISTINCT FROM replacement_id AND reversal_id IS DISTINCT FROM replacement_id)
);

INSERT INTO edu.role_permission (role_code, resource, action)
VALUES ('SUPER_ADMIN', 'PLATFORM_BILLING', 'UPDATE'), ('ADMIN', 'PLATFORM_BILLING', 'UPDATE'),
    ('FINANCE', 'PLATFORM_BILLING', 'UPDATE')
ON CONFLICT DO NOTHING;

GRANT UPDATE (status) ON edu.invoice TO edu_app;
GRANT INSERT (reversed_receipt_id) ON edu.receipt TO edu_app;
GRANT SELECT, INSERT ON edu.platform_invoice_adjustment, edu.platform_receipt_adjustment TO edu_app;
