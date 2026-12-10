ALTER TABLE edu.platform_product
    ADD COLUMN version bigint NOT NULL DEFAULT 0,
    ADD COLUMN created_at timestamptz,
    ADD COLUMN created_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN creation_key uuid,
    ADD COLUMN creation_name text,
    ADD COLUMN updated_at timestamptz,
    ADD COLUMN updated_by uuid REFERENCES edu.employee_user(id),
    ADD CONSTRAINT platform_product_creation_uq UNIQUE (created_by, creation_key);

ALTER TABLE edu.platform_product ALTER COLUMN created_at SET DEFAULT now();

ALTER TABLE edu.platform_contract ADD COLUMN product_name_snapshot text;
UPDATE edu.platform_contract contract
SET product_name_snapshot = product.name
FROM edu.platform_product product
WHERE contract.product_id = product.id;

INSERT INTO edu.role_permission (role_code, resource, action)
VALUES ('SUPER_ADMIN', 'PLATFORM_PRODUCT', 'READ'), ('SUPER_ADMIN', 'PLATFORM_PRODUCT', 'CREATE'),
    ('SUPER_ADMIN', 'PLATFORM_PRODUCT', 'UPDATE'),
    ('ADMIN', 'PLATFORM_PRODUCT', 'READ'), ('ADMIN', 'PLATFORM_PRODUCT', 'CREATE'),
    ('ADMIN', 'PLATFORM_PRODUCT', 'UPDATE')
ON CONFLICT DO NOTHING;

GRANT SELECT (version, created_by, creation_key, creation_name) ON edu.platform_product TO edu_app;
GRANT INSERT (id, name, active, created_by, creation_key, creation_name, updated_by, updated_at) ON edu.platform_product TO edu_app;
GRANT UPDATE (name, active, version, updated_at, updated_by) ON edu.platform_product TO edu_app;
GRANT SELECT (product_name_snapshot), INSERT (product_name_snapshot), UPDATE (product_name_snapshot)
    ON edu.platform_contract TO edu_app;
