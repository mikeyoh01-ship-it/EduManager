GRANT SELECT (type), UPDATE (instructor_id) ON TABLE edu.payee TO edu_app;

CREATE INDEX payee_instructor_idx ON edu.payee (instructor_id) WHERE instructor_id IS NOT NULL;

INSERT INTO edu.role_permission (role_code, resource, action) VALUES
    ('SUPER_ADMIN', 'INSTRUCTOR', 'MANAGE_PAYEE'),
    ('ADMIN', 'INSTRUCTOR', 'MANAGE_PAYEE')
ON CONFLICT DO NOTHING;
