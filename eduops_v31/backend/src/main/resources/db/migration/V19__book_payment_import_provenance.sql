CREATE TABLE edu.book_payment_import_batch (
    id uuid PRIMARY KEY,
    source_sha256 text NOT NULL CHECK (source_sha256 ~ '^[0-9a-f]{64}$'),
    mapping_sha256 text NOT NULL CHECK (mapping_sha256 ~ '^[0-9a-f]{64}$'),
    ledger_sha256 text NOT NULL CHECK (ledger_sha256 ~ '^[0-9a-f]{64}$'),
    approved_by uuid NOT NULL REFERENCES edu.employee_user(id),
    payment_count integer NOT NULL CHECK (payment_count > 0),
    payment_total numeric NOT NULL CHECK (payment_total > 0),
    imported_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (id, source_sha256)
);

CREATE TABLE edu.book_payment_import_item (
    batch_id uuid NOT NULL,
    source_sha256 text NOT NULL,
    source_locator text NOT NULL CHECK (source_locator ~ '^[1-9][0-9]{0,4}:[1-9][0-9]{0,8}$'),
    payment_id uuid NOT NULL UNIQUE REFERENCES edu.book_payment(payment_id),
    organization_id uuid NOT NULL REFERENCES edu.organization(id),
    PRIMARY KEY (source_sha256, source_locator),
    FOREIGN KEY (batch_id, source_sha256) REFERENCES edu.book_payment_import_batch(id, source_sha256)
);

CREATE INDEX book_payment_import_item_batch_idx ON edu.book_payment_import_item (batch_id);
