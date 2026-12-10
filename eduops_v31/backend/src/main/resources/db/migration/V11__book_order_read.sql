GRANT SELECT (id, run_id, organization_id, supplier_id, business_year, order_date, status, note)
    ON TABLE edu.book_order TO edu_app;
GRANT SELECT (id, order_id, title_snapshot, quantity, unit_price, amount)
    ON TABLE edu.book_order_item TO edu_app;
GRANT SELECT (id, name) ON TABLE edu.supplier TO edu_app;
GRANT SELECT (order_id, shipped_at) ON TABLE edu.shipment TO edu_app;

CREATE INDEX book_order_organization_idx ON edu.book_order (organization_id);
CREATE INDEX book_order_date_idx ON edu.book_order (order_date);
CREATE INDEX book_order_item_order_idx ON edu.book_order_item (order_id, id);
CREATE INDEX shipment_order_date_idx ON edu.shipment (order_id, shipped_at DESC);
