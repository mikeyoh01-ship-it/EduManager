ALTER TABLE edu.course_session ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE edu.course_session ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT now();
ALTER TABLE edu.course_session ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now();
ALTER TABLE edu.course_session ADD COLUMN created_by UUID REFERENCES edu.employee_user(id);
ALTER TABLE edu.course_session ADD COLUMN updated_by UUID REFERENCES edu.employee_user(id);
ALTER TABLE edu.course_session ADD COLUMN deleted_at TIMESTAMPTZ;
CREATE INDEX course_session_run_start_idx ON edu.course_session(run_id, start_at) WHERE deleted_at IS NULL;

REVOKE ALL PRIVILEGES ON TABLE edu.course_session FROM edu_app;
GRANT SELECT (id, run_id, start_at, end_at, title, version, deleted_at) ON TABLE edu.course_session TO edu_app;
GRANT INSERT (id, run_id, start_at, end_at, title, created_by, updated_by) ON TABLE edu.course_session TO edu_app;
GRANT UPDATE (start_at, end_at, title, version, updated_at, updated_by, deleted_at)
    ON TABLE edu.course_session TO edu_app;
