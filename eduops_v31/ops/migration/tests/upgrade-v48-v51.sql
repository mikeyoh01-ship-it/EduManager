-- Run only inside the disposable verification database after applying V1..V48.
BEGIN;
INSERT INTO edu.employee_user(login_id, display_name, password_hash, active)
VALUES ('upgrade.fixture', 'Upgrade fixture', 'disabled', false) RETURNING id AS actor \gset
INSERT INTO edu.organization(name) VALUES ('Fixture A') RETURNING id AS org_a \gset
INSERT INTO edu.organization(name) VALUES ('Fixture B') RETURNING id AS org_b \gset
INSERT INTO edu.organization_contact(organization_id, name, department) VALUES
    (:'org_a', 'A1', ' Team '), (:'org_a', 'A2', 'TEAM'), (:'org_a', 'A3', '  '),
    (:'org_b', 'B1', 'Team');
INSERT INTO edu.supplier(name) VALUES ('Original') RETURNING id AS supplier \gset
SELECT min(business_year) AS year FROM edu.education_year \gset
INSERT INTO edu.book_order(organization_id, supplier_id, business_year)
VALUES (:'org_a', :'supplier', :year), (:'org_b', NULL, :year);

INSERT INTO edu.excel_import_batch(id, actor_id, file_hash, schema_version, expires_at, registered_count, template)
VALUES (gen_random_uuid(), :'actor', repeat('a', 64), 1, '2026-01-01 12:30+09', 3, 'COURSES') RETURNING id AS batch \gset
INSERT INTO edu.excel_import_batch(id, actor_id, file_hash, schema_version, expires_at, template)
VALUES (gen_random_uuid(), :'actor', repeat('b', 64), 1, '2026-01-01 12:40+09', 'BOOKS');
INSERT INTO edu.audit_event(actor_id, action, target_type, target_id, outcome, request_id, occurred_at)
VALUES (:'actor', 'EXCEL_COURSES_COMMIT', 'EXCEL_IMPORT', :'batch', 'SUCCESS', 'fixture', '2026-01-01 12:02+09');

\i /migrations/V49__book_supplier_catalog.sql
\i /migrations/V50__organization_directory.sql
\i /migrations/V51__excel_import_history.sql

DO $$
BEGIN
    IF (SELECT count(*) FROM edu.organization_department) <> 2
       OR (SELECT count(*) FROM edu.organization_contact WHERE department_id IS NOT NULL) <> 3
       OR NOT EXISTS (SELECT FROM edu.organization_contact WHERE name = 'A1' AND department = ' Team ')
       OR EXISTS (SELECT FROM edu.organization_contact WHERE name = 'A3' AND department_id IS NOT NULL)
    THEN RAISE EXCEPTION 'Department mapping or original text changed'; END IF;
    IF has_table_privilege('edu_app', 'edu.excel_import_history', 'UPDATE, DELETE, TRUNCATE')
    THEN RAISE EXCEPTION 'History is mutable by runtime role'; END IF;
END $$;

SET LOCAL ROLE edu_app;
UPDATE edu.supplier SET name = 'Renamed' WHERE id = :'supplier';
INSERT INTO edu.book_order(organization_id, supplier_id, business_year)
VALUES (:'org_a', :'supplier', :year);
DO $$
BEGIN
    IF (SELECT count(*) FROM edu.book_order WHERE supplier_name_snapshot = 'Original') <> 1
       OR (SELECT count(*) FROM edu.book_order WHERE supplier_name_snapshot = 'Renamed') <> 1
       OR (SELECT count(*) FROM edu.book_order WHERE supplier_name_snapshot IS NULL) <> 1
    THEN RAISE EXCEPTION 'Supplier snapshot mismatch'; END IF;
    IF (SELECT count(*) FROM edu.excel_import_history h JOIN edu.employee_user u ON u.id = h.actor_id
        WHERE u.display_name = 'Upgrade fixture') <> 3
       OR NOT EXISTS (SELECT FROM edu.excel_import_history WHERE outcome = 'REGISTERED'
           AND row_count = 3 AND occurred_at = '2026-01-01 12:02+09')
       OR NOT EXISTS (SELECT FROM edu.excel_import_history WHERE outcome = 'VALIDATED'
           AND template = 'BOOKS' AND row_count IS NULL AND occurred_at = '2026-01-01 12:10+09')
    THEN RAISE EXCEPTION 'Import history mismatch'; END IF;
END $$;
ROLLBACK;
