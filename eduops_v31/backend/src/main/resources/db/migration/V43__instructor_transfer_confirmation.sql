CREATE TABLE edu.instructor_transfer_confirmation (
    payment_id uuid PRIMARY KEY REFERENCES edu.payment(id),
    instructor_payment_id uuid NOT NULL REFERENCES edu.instructor_payment(id),
    actor_id uuid NOT NULL REFERENCES edu.employee_user(id),
    request_key uuid NOT NULL,
    prior_version bigint NOT NULL CHECK (prior_version >= 0),
    confirmed_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (actor_id, request_key),
    UNIQUE (instructor_payment_id, prior_version)
);

CREATE INDEX payable_instructor_payment_idx ON edu.payable (instructor_payment_id)
    WHERE instructor_payment_id IS NOT NULL;

GRANT SELECT, INSERT ON edu.instructor_transfer_confirmation TO edu_app;
GRANT SELECT (transfer_ref), INSERT (transfer_ref) ON edu.payment TO edu_app;
GRANT SELECT (instructor_payment_id), INSERT (instructor_payment_id) ON edu.payable TO edu_app;
GRANT SELECT (approved_by, approved_at), UPDATE (actual_paid, paid_at) ON edu.instructor_payment TO edu_app;
