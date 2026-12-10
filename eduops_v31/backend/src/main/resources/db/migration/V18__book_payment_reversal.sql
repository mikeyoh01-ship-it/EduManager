CREATE TABLE edu.book_payment_reversal (
    original_payment_id uuid PRIMARY KEY REFERENCES edu.book_payment(payment_id),
    reversal_payment_id uuid NOT NULL UNIQUE REFERENCES edu.payment(id),
    replacement_payment_id uuid UNIQUE REFERENCES edu.book_payment(payment_id),
    reason text NOT NULL CHECK (length(btrim(reason)) BETWEEN 1 AND 300),
    created_by uuid NOT NULL REFERENCES edu.employee_user(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (original_payment_id IS DISTINCT FROM replacement_payment_id)
);

CREATE INDEX payment_reversed_payment_idx ON edu.payment (reversed_payment_id)
    WHERE reversed_payment_id IS NOT NULL;

GRANT INSERT (reversed_payment_id) ON edu.payment TO edu_app;
GRANT SELECT, INSERT ON edu.book_payment_reversal TO edu_app;
