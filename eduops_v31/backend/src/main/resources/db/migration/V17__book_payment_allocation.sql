ALTER TABLE edu.payable
    ADD CONSTRAINT payable_book_order_uq UNIQUE (book_order_id);

CREATE TABLE edu.book_payment (
    payment_id uuid PRIMARY KEY REFERENCES edu.payment(id),
    organization_id uuid NOT NULL REFERENCES edu.organization(id)
);
CREATE TABLE edu.book_payment_request (
    actor_id uuid NOT NULL REFERENCES edu.employee_user(id),
    request_key uuid NOT NULL,
    payment_id uuid NOT NULL REFERENCES edu.book_payment(payment_id),
    fingerprint text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (actor_id, request_key)
);
CREATE INDEX payment_allocation_payable_idx ON edu.payment_allocation (payable_id);

GRANT SELECT (id, amount, paid_at, status, reversed_payment_id) ON edu.payment TO edu_app;
GRANT INSERT (id, amount, paid_at) ON edu.payment TO edu_app;
GRANT SELECT (id, book_order_id, amount) ON edu.payable TO edu_app;
GRANT INSERT (id, book_order_id, amount) ON edu.payable TO edu_app;
GRANT SELECT, INSERT ON edu.book_payment, edu.payment_allocation TO edu_app;
GRANT SELECT (actor_id, request_key, payment_id, fingerprint),
    INSERT (actor_id, request_key, payment_id, fingerprint) ON edu.book_payment_request TO edu_app;
