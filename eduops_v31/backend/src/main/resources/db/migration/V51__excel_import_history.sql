CREATE TABLE edu.excel_import_history (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id uuid NOT NULL REFERENCES edu.employee_user(id),
    template text NOT NULL CHECK (template IN ('EDUCATION','BOOKS','INSTRUCTORS','PLATFORM','PAYMENTS','COURSES')),
    outcome text NOT NULL CHECK (outcome IN ('VALIDATED','VALIDATION_FAILED','REGISTERED','COMMIT_FAILED')),
    row_count integer CHECK (row_count >= 0),
    error_count integer CHECK (error_count >= 0),
    occurred_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

-- Existing validations were issued with a fixed 30 minute lifetime.
INSERT INTO edu.excel_import_history (actor_id, template, outcome, row_count, error_count, occurred_at)
SELECT actor_id, template, 'VALIDATED', registered_count, 0, expires_at - interval '30 minutes'
FROM edu.excel_import_batch;

INSERT INTO edu.excel_import_history (actor_id, template, outcome, row_count, error_count, occurred_at)
SELECT b.actor_id, b.template, 'REGISTERED', b.registered_count, 0, min(a.occurred_at)
FROM edu.excel_import_batch b
JOIN edu.audit_event a ON a.target_type = 'EXCEL_IMPORT' AND a.target_id = b.id::text
    AND a.action = 'EXCEL_' || b.template || '_COMMIT' AND a.outcome = 'SUCCESS'
WHERE b.registered_count IS NOT NULL
GROUP BY b.id;

CREATE INDEX excel_import_history_recent ON edu.excel_import_history (occurred_at DESC, id DESC);
CREATE INDEX excel_import_history_template ON edu.excel_import_history (template, occurred_at DESC, id DESC);
GRANT SELECT, INSERT ON edu.excel_import_history TO edu_app;
