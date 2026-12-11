-- Organization creation, replay, and versioned updates use these columns.
GRANT SELECT (version, created_by, creation_key, creation_name),
    INSERT (id, name, created_by, creation_key, creation_name),
    UPDATE (name, active, version)
ON edu.organization TO edu_app;

GRANT INSERT (user_id, organization_id) ON edu.employee_scope TO edu_app;

-- Alias replacement may add and remove aliases without deleting an organization.
GRANT INSERT (organization_id, alias), DELETE ON edu.organization_alias TO edu_app;
