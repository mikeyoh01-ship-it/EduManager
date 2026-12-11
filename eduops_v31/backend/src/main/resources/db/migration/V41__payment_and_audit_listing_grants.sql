-- The instructor payment list sorts by creation time.
GRANT SELECT (created_at) ON edu.instructor_payment TO edu_app;

-- Audit queries expose only the fields selected by the permission-checked API.
GRANT SELECT (id, actor_id, actor_login_id, action, target_type, target_id,
    outcome, request_id, safe_details, occurred_at)
ON edu.audit_event TO edu_app;
