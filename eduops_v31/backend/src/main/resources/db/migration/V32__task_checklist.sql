ALTER TABLE edu.task
    ADD COLUMN updated_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN updated_at timestamptz;

GRANT SELECT (id, run_id, owner_id, version) ON TABLE edu.task TO edu_app;
GRANT UPDATE (status, version, updated_by, updated_at) ON TABLE edu.task TO edu_app;

CREATE INDEX task_due_date_id_idx ON edu.task (due_date, id);
