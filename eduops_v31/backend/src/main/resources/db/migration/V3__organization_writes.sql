ALTER TABLE edu.organization
    ADD COLUMN created_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN creation_key uuid,
    ADD COLUMN creation_name text,
    ADD CONSTRAINT organization_creation_key_unique UNIQUE (created_by, creation_key),
    ADD CONSTRAINT organization_creation_metadata_complete
        CHECK (num_nonnulls(created_by, creation_key, creation_name) IN (0, 3));

INSERT INTO edu.role_permission (role_code, resource, action) VALUES
    ('SUPER_ADMIN', 'ORGANIZATION', 'CREATE'),
    ('SUPER_ADMIN', 'ORGANIZATION', 'UPDATE'),
    ('ADMIN', 'ORGANIZATION', 'CREATE'),
    ('ADMIN', 'ORGANIZATION', 'UPDATE')
ON CONFLICT (role_code, resource, action) DO NOTHING;
