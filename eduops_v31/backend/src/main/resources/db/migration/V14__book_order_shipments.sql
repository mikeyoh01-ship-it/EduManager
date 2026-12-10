ALTER TABLE edu.shipment
    ADD COLUMN created_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN creation_key uuid,
    ADD CONSTRAINT shipment_creation_key_uq UNIQUE (order_id, created_by, creation_key);

GRANT SELECT (id, method, tracking_no, status, created_by, creation_key) ON TABLE edu.shipment TO edu_app;
GRANT INSERT (id, order_id, shipped_at, method, tracking_no, status, created_by, creation_key)
    ON TABLE edu.shipment TO edu_app;
