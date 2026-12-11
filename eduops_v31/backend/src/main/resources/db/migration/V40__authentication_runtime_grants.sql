-- Allow the application account to authenticate and administer employees.
GRANT SELECT (id, login_id, display_name, password_hash, active, must_change_password,
    auth_version, failed_login_attempts, locked_until, last_login_at, created_at, updated_at),
    INSERT (id, login_id, display_name, password_hash, active, must_change_password),
    UPDATE (display_name, password_hash, active, must_change_password, auth_version,
        failed_login_attempts, locked_until, last_login_at, updated_at)
ON edu.employee_user TO edu_app;

GRANT SELECT (code, name) ON edu.role TO edu_app;
GRANT SELECT (user_id, role_code), INSERT (user_id, role_code), DELETE
ON edu.user_role TO edu_app;
GRANT SELECT (role_code, resource, action), INSERT (role_code, resource, action), DELETE
ON edu.role_permission TO edu_app;
