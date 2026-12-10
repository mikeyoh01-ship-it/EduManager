ALTER TABLE edu.instructor_payment
    ADD COLUMN creation_key uuid,
    ADD COLUMN request_fingerprint text,
    ADD COLUMN created_at timestamptz,
    ADD COLUMN course_name_snapshot text,
    ADD COLUMN lecture_start_date date,
    ADD COLUMN lecture_end_date date,
    ADD CONSTRAINT instructor_payment_creation_uq UNIQUE (requested_by, creation_key);

ALTER TABLE edu.instructor_payment ALTER COLUMN created_at SET DEFAULT now();

CREATE INDEX instructor_payment_reverse_idx ON edu.instructor_payment (reverse_of) WHERE reverse_of IS NOT NULL;

GRANT SELECT (instructor_id, legal_name) ON edu.payee TO edu_app;
GRANT SELECT (id, run_id, organization_id, payee_id, business_year, season_code, purpose, payment_kind,
    original_period, tax_mode, base_fee, material_fee, other_amount, reimbursed_amount, withholding_base,
    income_tax, local_tax, vat_amount, net_expected, source_net, actual_paid, status, paid_at, note, reverse_of,
    requested_by, creation_key, request_fingerprint, course_name_snapshot, lecture_start_date, lecture_end_date)
    ON edu.instructor_payment TO edu_app;
GRANT INSERT (id, run_id, organization_id, payee_id, business_year, season_code, purpose, payment_kind,
    tax_mode, base_fee, material_fee, other_amount, reimbursed_amount, status, requested_by, note,
    creation_key, request_fingerprint, course_name_snapshot, lecture_start_date, lecture_end_date)
    ON edu.instructor_payment TO edu_app;
