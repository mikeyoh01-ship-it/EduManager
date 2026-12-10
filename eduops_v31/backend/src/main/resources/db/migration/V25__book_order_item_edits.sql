ALTER TABLE edu.book_order_item
    ADD COLUMN removed_at timestamptz,
    ADD COLUMN removed_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN updated_at timestamptz,
    ADD COLUMN updated_by uuid REFERENCES edu.employee_user(id),
    ADD CONSTRAINT book_order_item_removed_actor_ck CHECK (num_nonnulls(removed_at, removed_by) IN (0, 2));

CREATE INDEX book_order_active_item_idx ON edu.book_order_item (order_id, id) WHERE removed_at IS NULL;

GRANT SELECT (book_id, removed_at) ON edu.book_order_item TO edu_app;
GRANT UPDATE (quantity, unit_price, updated_by, updated_at, removed_by, removed_at) ON edu.book_order_item TO edu_app;
