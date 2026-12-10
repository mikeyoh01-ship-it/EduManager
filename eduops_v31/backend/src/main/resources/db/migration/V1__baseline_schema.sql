-- PostgreSQL 17 baseline Flyway migration for EDU Operations Manager V3.1
-- Executed by migration role (edu_migrate / schema owner edu_owner), never by runtime edu_app.

CREATE SCHEMA IF NOT EXISTS edu;
SET search_path TO edu, public;

CREATE TABLE IF NOT EXISTS employee_user (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    login_id text NOT NULL UNIQUE,
    display_name text NOT NULL,
    password_hash text NOT NULL,
    active boolean NOT NULL DEFAULT true,
    must_change_password boolean NOT NULL DEFAULT true,
    auth_version bigint NOT NULL DEFAULT 0,
    failed_login_attempts integer NOT NULL DEFAULT 0,
    locked_until timestamptz,
    last_login_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS role (
    code text PRIMARY KEY,
    name text NOT NULL
);

CREATE TABLE IF NOT EXISTS user_role (
    user_id uuid REFERENCES employee_user(id),
    role_code text REFERENCES role(code),
    PRIMARY KEY (user_id, role_code)
);

CREATE TABLE IF NOT EXISTS role_permission (
    role_code text REFERENCES role(code),
    resource text NOT NULL,
    action text NOT NULL,
    PRIMARY KEY (role_code, resource, action)
);

CREATE TABLE IF NOT EXISTS organization (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name text NOT NULL,
    active boolean NOT NULL DEFAULT true,
    version bigint NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS organization_alias (
    alias text PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organization(id)
);

CREATE TABLE IF NOT EXISTS organization_contact (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id uuid NOT NULL REFERENCES organization(id),
    department text,
    name text NOT NULL,
    phone text,
    email text,
    active boolean DEFAULT true
);

CREATE TABLE IF NOT EXISTS employee_scope (
    user_id uuid REFERENCES employee_user(id),
    organization_id uuid REFERENCES organization(id),
    PRIMARY KEY (user_id, organization_id)
);

CREATE TABLE IF NOT EXISTS education_year (
    business_year smallint PRIMARY KEY CHECK (business_year BETWEEN 2000 AND 2200)
);

CREATE TABLE IF NOT EXISTS education_season (
    business_year smallint REFERENCES education_year(business_year),
    season_code text CHECK (season_code IN ('WINTER', 'FIRST_HALF', 'SUMMER', 'SECOND_HALF', 'UNCLASSIFIED')),
    start_date date,
    end_date date,
    sort_order smallint NOT NULL,
    PRIMARY KEY (business_year, season_code),
    CHECK (
        (start_date IS NULL AND end_date IS NULL AND season_code = 'UNCLASSIFIED')
        OR (start_date IS NOT NULL AND end_date IS NOT NULL AND start_date <= end_date AND season_code <> 'UNCLASSIFIED')
    )
);

CREATE TABLE IF NOT EXISTS course_master (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code text NOT NULL UNIQUE,
    active boolean NOT NULL DEFAULT true,
    review_status text NOT NULL DEFAULT 'PENDING',
    version bigint NOT NULL DEFAULT 0,
    created_at timestamptz DEFAULT now(),
    created_by uuid REFERENCES employee_user(id)
);

CREATE SEQUENCE IF NOT EXISTS course_code_seq;

CREATE TABLE IF NOT EXISTS course_revision (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    course_id uuid NOT NULL REFERENCES course_master(id),
    revision_no integer NOT NULL CHECK (revision_no > 0),
    name text NOT NULL,
    category text,
    default_hours numeric(8,2) CHECK (default_hours >= 0),
    delivery_mode text,
    textbook_note text,
    objective text,
    curriculum text,
    created_at timestamptz DEFAULT now(),
    created_by uuid REFERENCES employee_user(id),
    UNIQUE (course_id, revision_no),
    UNIQUE (course_id, id)
);

CREATE TABLE IF NOT EXISTS course_alias (
    alias text PRIMARY KEY,
    course_id uuid NOT NULL REFERENCES course_master(id)
);

CREATE TABLE IF NOT EXISTS instructor (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name text NOT NULL,
    primary_skill text,
    region text,
    education text,
    school text,
    phone text,
    email text,
    note text,
    active boolean DEFAULT true,
    version bigint DEFAULT 0
);

CREATE TABLE IF NOT EXISTS instructor_skill (
    instructor_id uuid REFERENCES instructor(id),
    skill text NOT NULL,
    PRIMARY KEY (instructor_id, skill)
);

CREATE TABLE IF NOT EXISTS course_run (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id uuid NOT NULL REFERENCES organization(id),
    course_id uuid,
    revision_id uuid,
    course_name text NOT NULL,
    business_year smallint NOT NULL,
    season_code text NOT NULL,
    start_date date,
    end_date date,
    original_period text,
    schedule_status text NOT NULL DEFAULT 'UNCONFIRMED',
    time_slot text,
    lecture_hours numeric(8,2) CHECK (lecture_hours >= 0),
    headcount integer CHECK (headcount >= 0),
    delivery_mode text,
    textbook_note text,
    objective_snapshot text,
    curriculum_snapshot text,
    revenue numeric(18,0) CHECK (revenue >= 0),
    contracted_instructor_fee numeric(18,0) CHECK (contracted_instructor_fee >= 0),
    planned_book_cost numeric(18,0) CHECK (planned_book_cost >= 0),
    fee_unit text CHECK (fee_unit IN ('HOUR', 'DAY', 'TOTAL', 'UNKNOWN')),
    owner_id uuid REFERENCES employee_user(id),
    status text NOT NULL DEFAULT 'PROPOSED' CHECK (status IN ('PROPOSED', 'NEGOTIATING', 'CONFIRMED', 'PREPARING', 'RUNNING', 'ENDED', 'CANCELLED', 'CLOSED')),
    invoice_status text NOT NULL DEFAULT 'UNKNOWN',
    settlement_status text NOT NULL DEFAULT 'UNKNOWN' CHECK (settlement_status IN ('UNKNOWN', 'UNBILLED', 'BILLED', 'PARTIAL', 'COMPLETE')),
    original_settlement text,
    report_status text DEFAULT 'UNKNOWN',
    contract_status text DEFAULT 'UNKNOWN',
    performance_certificate_status text DEFAULT 'UNKNOWN',
    instructor_payment_status text DEFAULT 'UNKNOWN',
    version bigint NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    created_by uuid REFERENCES employee_user(id),
    updated_by uuid REFERENCES employee_user(id),
    deleted_at timestamptz,
    FOREIGN KEY (business_year, season_code) REFERENCES education_season(business_year, season_code),
    FOREIGN KEY (course_id, revision_id) REFERENCES course_revision(course_id, id) MATCH FULL,
    CHECK (start_date <= end_date),
    CHECK (schedule_status <> 'CONFIRMED' OR (start_date IS NOT NULL AND end_date IS NOT NULL))
);

CREATE INDEX IF NOT EXISTS course_run_period_idx ON course_run(business_year, season_code, organization_id) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS course_run_end_idx ON course_run(end_date) WHERE deleted_at IS NULL AND settlement_status <> 'COMPLETE';

CREATE TABLE IF NOT EXISTS course_session (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id uuid NOT NULL REFERENCES course_run(id),
    start_at timestamptz NOT NULL,
    end_at timestamptz NOT NULL,
    title text,
    CHECK (start_at < end_at)
);

CREATE TABLE IF NOT EXISTS assignment (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id uuid NOT NULL REFERENCES course_run(id),
    instructor_id uuid NOT NULL REFERENCES instructor(id),
    fee_unit text NOT NULL CHECK (fee_unit IN ('HOUR', 'DAY', 'TOTAL', 'UNKNOWN')),
    unit_fee numeric(18,0),
    contracted_fee numeric(18,0),
    status text NOT NULL DEFAULT 'DRAFT',
    version bigint DEFAULT 0
);

CREATE TABLE IF NOT EXISTS session_assignment (
    session_id uuid REFERENCES course_session(id),
    assignment_id uuid REFERENCES assignment(id),
    PRIMARY KEY (session_id, assignment_id)
);

CREATE INDEX IF NOT EXISTS assignment_instructor_idx ON assignment(instructor_id);

CREATE TABLE IF NOT EXISTS supplier (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name text NOT NULL,
    contact text,
    active boolean DEFAULT true
);

CREATE TABLE IF NOT EXISTS book (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    isbn text,
    title text NOT NULL,
    edition text,
    list_price numeric(18,0),
    active boolean DEFAULT true
);

CREATE TABLE IF NOT EXISTS course_textbook (
    course_id uuid REFERENCES course_master(id),
    book_id uuid REFERENCES book(id),
    PRIMARY KEY (course_id, book_id)
);

CREATE TABLE IF NOT EXISTS course_instructor (
    course_id uuid REFERENCES course_master(id),
    instructor_id uuid REFERENCES instructor(id),
    PRIMARY KEY (course_id, instructor_id)
);

CREATE TABLE IF NOT EXISTS book_order (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id uuid REFERENCES course_run(id),
    organization_id uuid NOT NULL REFERENCES organization(id),
    supplier_id uuid REFERENCES supplier(id),
    business_year smallint NOT NULL REFERENCES education_year(business_year),
    order_date date,
    status text NOT NULL DEFAULT 'DRAFT',
    shipping_fee numeric(18,0) NOT NULL DEFAULT 0 CHECK (shipping_fee >= 0),
    note text,
    version bigint NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS book_order_run_idx ON book_order(run_id);

CREATE TABLE IF NOT EXISTS book_order_item (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id uuid NOT NULL REFERENCES book_order(id),
    book_id uuid REFERENCES book(id),
    title_snapshot text NOT NULL,
    quantity integer NOT NULL CHECK (quantity > 0),
    unit_price numeric(18,0) NOT NULL CHECK (unit_price >= 0),
    list_price numeric(18,0),
    amount numeric(18,0) GENERATED ALWAYS AS (quantity * unit_price) STORED
);

CREATE TABLE IF NOT EXISTS shipment (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id uuid NOT NULL REFERENCES book_order(id),
    method text,
    shipped_at timestamptz,
    tracking_no text,
    status text NOT NULL DEFAULT 'PENDING'
);

CREATE TABLE IF NOT EXISTS return_item (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    item_id uuid NOT NULL REFERENCES book_order_item(id),
    quantity integer NOT NULL CHECK (quantity > 0),
    refund_amount numeric(18,0) NOT NULL CHECK (refund_amount >= 0),
    return_fee numeric(18,0) DEFAULT 0 CHECK (return_fee >= 0),
    status text NOT NULL DEFAULT 'PENDING'
);

CREATE TABLE IF NOT EXISTS platform_product (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name text NOT NULL UNIQUE,
    active boolean DEFAULT true
);

CREATE TABLE IF NOT EXISTS platform_contract (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id uuid NOT NULL REFERENCES organization(id),
    product_id uuid REFERENCES platform_product(id),
    business_year smallint NOT NULL REFERENCES education_year(business_year),
    service_name text,
    start_date date,
    end_date date,
    original_period text,
    scope_note text,
    revenue numeric(18,0),
    status text DEFAULT 'UNKNOWN',
    settlement_status text DEFAULT 'UNKNOWN',
    invoice_status text DEFAULT 'UNKNOWN',
    report_status text DEFAULT 'UNKNOWN',
    owner_id uuid REFERENCES employee_user(id),
    version bigint DEFAULT 0,
    CHECK (start_date <= end_date)
);

CREATE TABLE IF NOT EXISTS payee (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    instructor_id uuid REFERENCES instructor(id),
    type text NOT NULL CHECK (type IN ('PERSON', 'SOLE_PROPRIETOR', 'CORPORATION')),
    legal_name text NOT NULL,
    business_no text,
    active boolean DEFAULT true
);

-- OpenBao transit ciphertext only. Never grant this table to reporting/export role.
CREATE TABLE IF NOT EXISTS payee_secure (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    payee_id uuid NOT NULL REFERENCES payee(id),
    revision_no integer NOT NULL CHECK (revision_no > 0),
    rrn_cipher text CHECK (rrn_cipher IS NULL OR rrn_cipher LIKE 'vault:v%:%'),
    account_cipher text CHECK (account_cipher IS NULL OR account_cipher LIKE 'vault:v%:%'),
    holder_cipher text CHECK (holder_cipher IS NULL OR holder_cipher LIKE 'vault:v%:%'),
    bank_name text,
    account_last4 char(4),
    lawful_basis_code text,
    created_at timestamptz DEFAULT now(),
    created_by uuid REFERENCES employee_user(id),
    UNIQUE (payee_id, revision_no),
    UNIQUE (payee_id, id)
);

CREATE TABLE IF NOT EXISTS payment_batch (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    business_year smallint NOT NULL,
    season_code text NOT NULL,
    batch_no integer NOT NULL CHECK (batch_no > 0),
    status text DEFAULT 'DRAFT',
    UNIQUE (business_year, season_code, batch_no),
    FOREIGN KEY (business_year, season_code) REFERENCES education_season(business_year, season_code)
);

CREATE TABLE IF NOT EXISTS instructor_payment (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id uuid REFERENCES course_run(id),
    organization_id uuid NOT NULL REFERENCES organization(id),
    payee_id uuid NOT NULL REFERENCES payee(id),
    account_version_id uuid,
    batch_id uuid REFERENCES payment_batch(id),
    business_year smallint NOT NULL,
    season_code text NOT NULL,
    purpose text NOT NULL,
    payment_kind text,
    original_period text,
    tax_mode text NOT NULL CHECK (tax_mode IN ('PERSON_33', 'PERSON_88', 'VAT_EXTRA', 'VAT_INCLUDED', 'EXEMPT', 'REVIEW')),
    tax_rule_version text,
    base_fee numeric(18,0) CHECK (base_fee >= 0),
    material_fee numeric(18,0) DEFAULT 0 CHECK (material_fee >= 0),
    other_amount numeric(18,0) DEFAULT 0 CHECK (other_amount >= 0),
    reimbursed_amount numeric(18,0) DEFAULT 0 CHECK (reimbursed_amount >= 0),
    withholding_base numeric(18,0),
    income_tax numeric(18,0),
    local_tax numeric(18,0),
    supply_amount numeric(18,0),
    vat_amount numeric(18,0),
    gross_amount numeric(18,0),
    net_expected numeric(18,0),
    source_net numeric(18,4),
    source_tax numeric(18,4),
    status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'SUBMITTED', 'REVIEWED', 'APPROVED', 'PARTIAL', 'PAID', 'REVERSED', 'REVIEW_REQUIRED')),
    actual_paid numeric(18,0),
    paid_at timestamptz,
    requested_by uuid REFERENCES employee_user(id),
    approved_by uuid REFERENCES employee_user(id),
    approved_at timestamptz,
    reverse_of uuid REFERENCES instructor_payment(id),
    note text,
    version bigint DEFAULT 0,
    FOREIGN KEY (business_year, season_code) REFERENCES education_season(business_year, season_code),
    FOREIGN KEY (payee_id, account_version_id) REFERENCES payee_secure(payee_id, id),
    CHECK (approved_by IS NULL OR requested_by IS DISTINCT FROM approved_by),
    CHECK (status <> 'PAID' OR (paid_at IS NOT NULL AND actual_paid IS NOT NULL AND approved_by IS NOT NULL))
);

CREATE INDEX IF NOT EXISTS instructor_payment_period_idx ON instructor_payment(business_year, season_code, organization_id);
CREATE INDEX IF NOT EXISTS instructor_payment_run_idx ON instructor_payment(run_id);

CREATE TABLE IF NOT EXISTS payment_expense (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    instructor_payment_id uuid NOT NULL REFERENCES instructor_payment(id),
    kind text NOT NULL,
    amount numeric(18,0) NOT NULL CHECK (amount >= 0),
    withholding_included boolean NOT NULL,
    vat_included boolean NOT NULL
);

CREATE TABLE IF NOT EXISTS payment (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    amount numeric(18,0) NOT NULL CHECK (amount > 0),
    paid_at timestamptz NOT NULL,
    transfer_ref text UNIQUE,
    status text NOT NULL DEFAULT 'CONFIRMED',
    reversed_payment_id uuid REFERENCES payment(id)
);

CREATE TABLE IF NOT EXISTS payable (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    book_order_id uuid REFERENCES book_order(id),
    instructor_payment_id uuid REFERENCES instructor_payment(id),
    amount numeric(18,0) NOT NULL CHECK (amount >= 0),
    CHECK (num_nonnulls(book_order_id, instructor_payment_id) = 1)
);

CREATE TABLE IF NOT EXISTS payment_allocation (
    payment_id uuid REFERENCES payment(id),
    payable_id uuid REFERENCES payable(id),
    amount numeric(18,0) NOT NULL CHECK (amount > 0),
    PRIMARY KEY (payment_id, payable_id)
);

CREATE TABLE IF NOT EXISTS tax_remittance (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    instructor_payment_id uuid NOT NULL REFERENCES instructor_payment(id),
    tax_month date NOT NULL,
    income_tax numeric(18,0),
    local_tax numeric(18,0),
    filed_at timestamptz,
    paid_at timestamptz,
    status text DEFAULT 'PENDING'
);

CREATE TABLE IF NOT EXISTS invoice (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id uuid REFERENCES course_run(id),
    platform_contract_id uuid REFERENCES platform_contract(id),
    invoice_no text,
    issued_on date,
    due_date date,
    amount numeric(18,0) NOT NULL CHECK (amount >= 0),
    status text NOT NULL,
    CHECK (num_nonnulls(run_id, platform_contract_id) = 1)
);

CREATE TABLE IF NOT EXISTS receipt (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    amount numeric(18,0) NOT NULL CHECK (amount > 0),
    received_at timestamptz NOT NULL,
    reference_no text UNIQUE,
    status text NOT NULL,
    reversed_receipt_id uuid REFERENCES receipt(id)
);

CREATE TABLE IF NOT EXISTS receipt_allocation (
    receipt_id uuid REFERENCES receipt(id),
    invoice_id uuid REFERENCES invoice(id),
    amount numeric(18,0) NOT NULL CHECK (amount > 0),
    PRIMARY KEY (receipt_id, invoice_id)
);

CREATE TABLE IF NOT EXISTS task (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id uuid REFERENCES course_run(id),
    platform_contract_id uuid REFERENCES platform_contract(id),
    task_type text NOT NULL,
    due_date date,
    owner_id uuid REFERENCES employee_user(id),
    status text NOT NULL DEFAULT 'UNKNOWN',
    dedup_key text NOT NULL UNIQUE,
    version bigint DEFAULT 0,
    CHECK (num_nonnulls(run_id, platform_contract_id) = 1)
);

CREATE TABLE IF NOT EXISTS attachment (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    storage_key text NOT NULL UNIQUE,
    original_name text NOT NULL,
    media_type text NOT NULL,
    size_bytes bigint NOT NULL CHECK (size_bytes >= 0),
    sha256 text NOT NULL,
    wrapped_dek text NOT NULL CHECK (wrapped_dek LIKE 'vault:v%:%'),
    nonce bytea NOT NULL,
    scan_status text NOT NULL,
    owner_type text NOT NULL,
    owner_id uuid NOT NULL,
    retention_until date,
    created_at timestamptz DEFAULT now(),
    created_by uuid REFERENCES employee_user(id)
);

CREATE TABLE IF NOT EXISTS audit_event (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_id uuid REFERENCES employee_user(id),
    actor_login_id text,
    action text NOT NULL,
    target_type text,
    target_id text,
    outcome text NOT NULL,
    request_id text NOT NULL,
    safe_details jsonb,
    occurred_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS audit_event_time_idx ON audit_event(occurred_at DESC);
CREATE INDEX IF NOT EXISTS audit_event_action_idx ON audit_event(action, occurred_at DESC);

CREATE TABLE IF NOT EXISTS import_job (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    dataset text NOT NULL,
    schema_version text NOT NULL,
    actor_id uuid NOT NULL REFERENCES employee_user(id),
    file_hash char(64) NOT NULL,
    status text NOT NULL,
    row_count integer NOT NULL CHECK (row_count BETWEEN 0 AND 1000),
    valid_count integer NOT NULL DEFAULT 0,
    error_count integer NOT NULL DEFAULT 0,
    created_at timestamptz DEFAULT now(),
    committed_at timestamptz,
    expires_at timestamptz NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS import_once_idx ON import_job(dataset, file_hash) WHERE status = 'COMMITTED';

CREATE TABLE IF NOT EXISTS import_error (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_id uuid NOT NULL REFERENCES import_job(id),
    row_no integer NOT NULL,
    column_code text,
    error_code text NOT NULL,
    safe_message text NOT NULL
);

CREATE TABLE IF NOT EXISTS import_result (
    job_id uuid REFERENCES import_job(id),
    target_id uuid NOT NULL,
    row_no integer NOT NULL,
    PRIMARY KEY (job_id, row_no)
);

CREATE TABLE IF NOT EXISTS source_mapping (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    dataset text NOT NULL,
    file_hash char(64) NOT NULL,
    sheet_name text NOT NULL,
    row_no integer NOT NULL,
    target_id uuid,
    review_status text NOT NULL,
    safe_original jsonb,
    UNIQUE (dataset, file_hash, sheet_name, row_no)
);

CREATE TABLE IF NOT EXISTS user_list_preference (
    user_id uuid REFERENCES employee_user(id),
    menu_key text NOT NULL,
    history_type text NOT NULL DEFAULT '',
    visible_columns jsonb NOT NULL,
    page_size integer NOT NULL DEFAULT 20 CHECK (page_size IN (0, 20, 30, 50, 100)),
    updated_at timestamptz DEFAULT now(),
    PRIMARY KEY (user_id, menu_key, history_type)
);

CREATE TABLE IF NOT EXISTS idempotency_record (
    actor_id uuid REFERENCES employee_user(id),
    operation text NOT NULL,
    request_key text NOT NULL,
    request_hash text NOT NULL,
    target_id uuid,
    created_at timestamptz DEFAULT now(),
    PRIMARY KEY (actor_id, operation, request_key)
);

CREATE TABLE IF NOT EXISTS common_code (
    group_code text NOT NULL,
    code text NOT NULL,
    name text NOT NULL,
    active boolean DEFAULT true,
    sort_order integer DEFAULT 0,
    PRIMARY KEY (group_code, code)
);

CREATE OR REPLACE VIEW course_run_status AS
SELECT r.*,
       (
           r.end_date IS NOT NULL
           AND r.status <> 'CANCELLED'
           AND r.settlement_status <> 'COMPLETE'
           AND (r.end_date + interval '3 months')::date <= (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::date
       ) AS settlement_overdue
FROM course_run r
WHERE deleted_at IS NULL;
