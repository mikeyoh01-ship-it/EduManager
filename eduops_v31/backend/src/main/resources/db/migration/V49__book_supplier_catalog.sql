INSERT INTO edu.role_permission(role_code, resource, action)
VALUES ('ADMIN', 'BOOK_ORDER', 'MANAGE_CATALOG'), ('SUPER_ADMIN', 'BOOK_ORDER', 'MANAGE_CATALOG')
ON CONFLICT DO NOTHING;

ALTER TABLE edu.book
    ADD COLUMN version bigint NOT NULL DEFAULT 0 CHECK (version >= 0),
    ADD COLUMN updated_at timestamptz,
    ADD COLUMN updated_by uuid REFERENCES edu.employee_user(id);
ALTER TABLE edu.supplier
    ADD COLUMN version bigint NOT NULL DEFAULT 0 CHECK (version >= 0),
    ADD COLUMN updated_at timestamptz,
    ADD COLUMN updated_by uuid REFERENCES edu.employee_user(id);

GRANT SELECT (version), INSERT (id,title,edition,isbn,list_price,active,updated_at,updated_by),
    UPDATE (title,edition,isbn,list_price,active,updated_at,updated_by,version) ON edu.book TO edu_app;
GRANT SELECT (version,contact), INSERT (id,name,contact,active,updated_at,updated_by),
    UPDATE (name,contact,active,updated_at,updated_by,version) ON edu.supplier TO edu_app;

ALTER TABLE edu.book_order ADD COLUMN supplier_name_snapshot text;
UPDATE edu.book_order o SET supplier_name_snapshot = s.name
FROM edu.supplier s WHERE s.id = o.supplier_id;
GRANT SELECT (supplier_name_snapshot) ON edu.book_order TO edu_app;

CREATE FUNCTION edu.capture_book_order_supplier() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    SELECT name INTO NEW.supplier_name_snapshot FROM edu.supplier WHERE id = NEW.supplier_id;
    RETURN NEW;
END;
$$;
CREATE TRIGGER book_order_supplier_snapshot
    BEFORE INSERT ON edu.book_order FOR EACH ROW EXECUTE FUNCTION edu.capture_book_order_supplier();
