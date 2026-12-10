-- Explicit per-user, per-payee, per-action grants. Empty table means deny by default.
CREATE TABLE edu.payee_secure_access (
    payee_id UUID NOT NULL REFERENCES edu.payee(id) ON DELETE RESTRICT,
    user_id UUID NOT NULL REFERENCES edu.employee_user(id) ON DELETE RESTRICT,
    action VARCHAR(16) NOT NULL CHECK (action IN ('WRITE', 'REVEAL')),
    granted_by UUID NOT NULL REFERENCES edu.employee_user(id) ON DELETE RESTRICT,
    granted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (payee_id, user_id, action)
);

REVOKE ALL PRIVILEGES ON TABLE edu.payee_secure_access FROM edu_app;
GRANT SELECT, INSERT, DELETE ON TABLE edu.payee_secure_access TO edu_app;
GRANT SELECT (id, active) ON TABLE edu.employee_user TO edu_app;
