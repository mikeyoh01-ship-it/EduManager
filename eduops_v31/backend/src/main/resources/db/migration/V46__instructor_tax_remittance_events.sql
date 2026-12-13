CREATE TABLE edu.instructor_remittance_event (
    instructor_payment_id uuid NOT NULL REFERENCES edu.instructor_payment(id),
    remittance_id uuid NOT NULL REFERENCES edu.tax_remittance(id),
    payment_version bigint NOT NULL CHECK (payment_version >= 0),
    step text NOT NULL CHECK (step IN ('FILE', 'PAY')),
    actor_id uuid NOT NULL REFERENCES edu.employee_user(id),
    request_key uuid NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (actor_id, request_key),
    UNIQUE (instructor_payment_id, step),
    UNIQUE (remittance_id, step)
);
CREATE INDEX tax_remittance_instructor_idx ON edu.tax_remittance (instructor_payment_id);
GRANT SELECT, INSERT ON edu.instructor_remittance_event TO edu_app;
GRANT SELECT, INSERT ON edu.tax_remittance TO edu_app;
GRANT UPDATE (paid_at, status) ON edu.tax_remittance TO edu_app;

INSERT INTO edu.role_permission (role_code, resource, action)
VALUES ('FINANCE', 'INSTRUCTOR_PAYMENT', 'RECORD_TAX')
ON CONFLICT DO NOTHING;
