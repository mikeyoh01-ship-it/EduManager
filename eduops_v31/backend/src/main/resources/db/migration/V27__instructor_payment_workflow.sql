CREATE TABLE edu.instructor_payment_transition (
    payment_id uuid NOT NULL REFERENCES edu.instructor_payment(id),
    actor_id uuid NOT NULL REFERENCES edu.employee_user(id),
    request_key uuid NOT NULL,
    action text NOT NULL CHECK (action IN ('SUBMIT', 'REVIEW', 'APPROVE')),
    prior_version bigint NOT NULL CHECK (prior_version >= 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (actor_id, request_key),
    UNIQUE (payment_id, prior_version)
);

INSERT INTO edu.role_permission (role_code, resource, action)
VALUES ('SUPER_ADMIN', 'INSTRUCTOR_PAYMENT', 'SUBMIT'), ('STAFF', 'INSTRUCTOR_PAYMENT', 'SUBMIT'),
    ('FINANCE', 'INSTRUCTOR_PAYMENT', 'SUBMIT')
ON CONFLICT DO NOTHING;

GRANT SELECT (version, account_version_id, tax_rule_version, gross_amount) ON edu.instructor_payment TO edu_app;
GRANT UPDATE (purpose, payment_kind, note, base_fee, material_fee, other_amount, reimbursed_amount,
    tax_mode, tax_rule_version, withholding_base, income_tax, local_tax, supply_amount, vat_amount, gross_amount, net_expected,
    status, version, approved_by, approved_at) ON edu.instructor_payment TO edu_app;
GRANT SELECT, INSERT ON edu.instructor_payment_transition TO edu_app;
