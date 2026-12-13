CREATE TABLE edu.instructor_transfer_reversal (
    original_id uuid PRIMARY KEY REFERENCES edu.instructor_transfer_confirmation(payment_id),
    reversal_id uuid NOT NULL UNIQUE REFERENCES edu.payment(id),
    replacement_id uuid UNIQUE REFERENCES edu.instructor_transfer_confirmation(payment_id)
        DEFERRABLE INITIALLY DEFERRED,
    reason text NOT NULL CHECK (reason IN ('ENTRY_ERROR','DUPLICATE','RETURNED')),
    actor_id uuid NOT NULL REFERENCES edu.employee_user(id),
    request_key uuid NOT NULL,
    prior_version bigint NOT NULL CHECK (prior_version >= 0),
    result_status text NOT NULL CHECK (result_status IN ('APPROVED','PARTIAL','PAID')),
    recorded_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (actor_id, request_key),
    CHECK (original_id IS DISTINCT FROM replacement_id)
);

GRANT SELECT, INSERT ON edu.instructor_transfer_reversal TO edu_app;
