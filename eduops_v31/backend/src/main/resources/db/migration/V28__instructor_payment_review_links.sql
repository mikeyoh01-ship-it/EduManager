ALTER TABLE edu.payee_secure_access DROP CONSTRAINT payee_secure_access_action_check;
ALTER TABLE edu.payee_secure_access ADD CONSTRAINT payee_secure_access_action_check CHECK (action IN ('WRITE', 'REVEAL', 'LINK'));

CREATE TABLE edu.instructor_payment_tax_review (
    payment_id uuid NOT NULL REFERENCES edu.instructor_payment(id),
    payment_version bigint NOT NULL CHECK (payment_version > 0),
    reviewer_id uuid NOT NULL REFERENCES edu.employee_user(id),
    evidence_ref text NOT NULL CHECK (length(btrim(evidence_ref)) BETWEEN 1 AND 120),
    tax_rule_version text NOT NULL CHECK (length(btrim(tax_rule_version)) BETWEEN 1 AND 100),
    tax_mode text NOT NULL CHECK (tax_mode IN ('PERSON_33', 'PERSON_88', 'VAT_EXTRA', 'VAT_INCLUDED', 'EXEMPT')),
    withholding_base numeric(18,0) NOT NULL CHECK (withholding_base >= 0),
    income_tax numeric(18,0) NOT NULL CHECK (income_tax >= 0),
    local_tax numeric(18,0) NOT NULL CHECK (local_tax >= 0),
    supply_amount numeric(18,0) CHECK (supply_amount >= 0),
    vat_amount numeric(18,0) CHECK (vat_amount >= 0),
    gross_amount numeric(18,0) NOT NULL CHECK (gross_amount > 0),
    net_expected numeric(18,0) NOT NULL CHECK (net_expected > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (payment_id, payment_version),
    CHECK (gross_amount - income_tax - local_tax = net_expected),
    CHECK (tax_mode NOT IN ('VAT_EXTRA', 'VAT_INCLUDED') OR (supply_amount IS NOT NULL AND vat_amount IS NOT NULL))
);

GRANT SELECT, INSERT ON edu.instructor_payment_tax_review TO edu_app;
GRANT SELECT (supply_amount), UPDATE (account_version_id) ON edu.instructor_payment TO edu_app;
