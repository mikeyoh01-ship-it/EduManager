ALTER TABLE edu.payment_batch
    ADD COLUMN approved_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN approved_at timestamptz,
    ADD COLUMN request_fingerprint text,
    ADD CONSTRAINT payment_batch_approval_metadata CHECK (
        request_fingerprint IS NULL OR
        (approved_by IS NOT NULL AND approved_at IS NOT NULL AND length(request_fingerprint) = 64)
    );

CREATE INDEX instructor_payment_batch_idx ON edu.instructor_payment(batch_id) WHERE batch_id IS NOT NULL;
GRANT SELECT, INSERT ON edu.payment_batch TO edu_app;
GRANT SELECT (batch_id), UPDATE (batch_id) ON edu.instructor_payment TO edu_app;
