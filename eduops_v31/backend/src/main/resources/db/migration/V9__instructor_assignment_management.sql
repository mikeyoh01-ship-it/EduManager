ALTER TABLE edu.assignment ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT now();
ALTER TABLE edu.assignment ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now();
ALTER TABLE edu.assignment ADD COLUMN created_by UUID REFERENCES edu.employee_user(id);
ALTER TABLE edu.assignment ADD COLUMN updated_by UUID REFERENCES edu.employee_user(id);
ALTER TABLE edu.assignment ADD COLUMN deleted_at TIMESTAMPTZ;
ALTER TABLE edu.assignment ADD COLUMN creation_key UUID;
UPDATE edu.assignment SET version = 0 WHERE version IS NULL;
ALTER TABLE edu.assignment ALTER COLUMN version SET DEFAULT 0;
ALTER TABLE edu.assignment ALTER COLUMN version SET NOT NULL;
ALTER TABLE edu.session_assignment ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT now();
ALTER TABLE edu.session_assignment ADD COLUMN created_by UUID REFERENCES edu.employee_user(id);
ALTER TABLE edu.session_assignment ADD COLUMN deleted_at TIMESTAMPTZ;

CREATE UNIQUE INDEX assignment_run_instructor_active_uq
    ON edu.assignment(run_id, instructor_id) WHERE deleted_at IS NULL;
ALTER TABLE edu.assignment ADD CONSTRAINT uq_assignment_created_by_key UNIQUE (created_by, creation_key);
CREATE INDEX session_assignment_active_idx ON edu.session_assignment(assignment_id, session_id) WHERE deleted_at IS NULL;

GRANT USAGE ON SCHEMA edu TO edu_app;
REVOKE ALL PRIVILEGES ON TABLE edu.assignment FROM edu_app;
REVOKE ALL PRIVILEGES ON TABLE edu.session_assignment FROM edu_app;
REVOKE ALL PRIVILEGES ON TABLE edu.instructor FROM edu_app;
GRANT SELECT (id, run_id, instructor_id, fee_unit, status, version, deleted_at, created_by, creation_key)
    ON TABLE edu.assignment TO edu_app;
GRANT INSERT (id, run_id, instructor_id, fee_unit, status, version, created_by, updated_by, creation_key)
    ON TABLE edu.assignment TO edu_app;
GRANT UPDATE (version, updated_at, updated_by, deleted_at) ON TABLE edu.assignment TO edu_app;
GRANT SELECT (session_id, assignment_id, deleted_at) ON TABLE edu.session_assignment TO edu_app;
GRANT INSERT (session_id, assignment_id, created_by) ON TABLE edu.session_assignment TO edu_app;
GRANT UPDATE (deleted_at) ON TABLE edu.session_assignment TO edu_app;
GRANT SELECT (id, name, primary_skill, active) ON TABLE edu.instructor TO edu_app;
