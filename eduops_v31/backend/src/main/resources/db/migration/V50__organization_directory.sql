CREATE TABLE edu.organization_department (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id uuid NOT NULL REFERENCES edu.organization(id),
    name text NOT NULL CHECK (length(btrim(name)) > 0),
    active boolean NOT NULL DEFAULT true,
    version bigint NOT NULL DEFAULT 0 CHECK (version >= 0),
    updated_at timestamptz NOT NULL DEFAULT now(),
    updated_by uuid REFERENCES edu.employee_user(id),
    UNIQUE (organization_id, id)
);
CREATE UNIQUE INDEX organization_department_name_idx
    ON edu.organization_department (organization_id, lower(btrim(name)));

ALTER TABLE edu.organization_contact
    ADD COLUMN department_id uuid,
    ADD COLUMN version bigint NOT NULL DEFAULT 0 CHECK (version >= 0),
    ADD COLUMN updated_at timestamptz,
    ADD COLUMN updated_by uuid REFERENCES edu.employee_user(id),
    ADD CONSTRAINT contact_department_org_fk FOREIGN KEY (organization_id, department_id)
        REFERENCES edu.organization_department (organization_id, id);
CREATE INDEX organization_contact_department_idx ON edu.organization_contact (organization_id, department_id);

-- Keep the imported department text for reconciliation. New writes use department_id.
INSERT INTO edu.organization_department (organization_id, name)
SELECT organization_id, MIN(btrim(department)) FROM edu.organization_contact
WHERE NULLIF(btrim(department), '') IS NOT NULL
GROUP BY organization_id, lower(btrim(department));
UPDATE edu.organization_contact c SET department_id = d.id
FROM edu.organization_department d
WHERE c.organization_id = d.organization_id AND lower(btrim(c.department)) = lower(d.name);

GRANT SELECT (id,organization_id,name,active,version),
    INSERT (id,organization_id,name,updated_by), UPDATE (name,active,version,updated_at,updated_by)
    ON edu.organization_department TO edu_app;
GRANT SELECT (id,organization_id,department_id,name,phone,email,active,version),
    INSERT (id,organization_id,department_id,name,phone,email,active,updated_by,updated_at),
    UPDATE (department_id,name,phone,email,active,version,updated_at,updated_by)
    ON edu.organization_contact TO edu_app;

INSERT INTO edu.role_permission (role_code, resource, action) VALUES
    ('ADMIN','ORGANIZATION','READ_CONTACT'), ('ADMIN','ORGANIZATION','MANAGE_CONTACT'),
    ('SUPER_ADMIN','ORGANIZATION','READ_CONTACT'), ('SUPER_ADMIN','ORGANIZATION','MANAGE_CONTACT')
ON CONFLICT DO NOTHING;
