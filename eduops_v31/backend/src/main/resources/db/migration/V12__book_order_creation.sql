ALTER TABLE edu.book_order
    ADD COLUMN created_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN creation_key uuid,
    ADD COLUMN request_fingerprint text,
    ADD CONSTRAINT book_order_creation_key_uq UNIQUE (created_by, creation_key);

GRANT SELECT (created_by, creation_key, request_fingerprint) ON TABLE edu.book_order TO edu_app;
GRANT INSERT (id, run_id, organization_id, supplier_id, business_year, order_date, note,
    created_by, creation_key, request_fingerprint) ON TABLE edu.book_order TO edu_app;
GRANT INSERT (order_id, book_id, title_snapshot, quantity, unit_price, list_price)
    ON TABLE edu.book_order_item TO edu_app;
GRANT SELECT (active) ON TABLE edu.supplier TO edu_app;
GRANT SELECT (id, title, edition, isbn, active, list_price) ON TABLE edu.book TO edu_app;
GRANT SELECT (business_year) ON TABLE edu.education_year TO edu_app;
