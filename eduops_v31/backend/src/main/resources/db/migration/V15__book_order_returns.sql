ALTER TABLE edu.return_item
    ADD COLUMN created_at timestamptz,
    ADD COLUMN created_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN creation_key uuid,
    ADD CONSTRAINT return_item_creation_key_uq UNIQUE (item_id, created_by, creation_key);

GRANT SELECT (id, item_id, quantity, refund_amount, return_fee, status, created_at, created_by, creation_key)
    ON TABLE edu.return_item TO edu_app;
GRANT INSERT (id, item_id, quantity, refund_amount, return_fee, status, created_at, created_by, creation_key)
    ON TABLE edu.return_item TO edu_app;
