ALTER TABLE edu.instructor
    ADD COLUMN created_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN creation_key uuid,
    ADD COLUMN creation_hash text,
    ADD COLUMN updated_by uuid REFERENCES edu.employee_user(id),
    ADD COLUMN updated_at timestamptz,
    ADD CONSTRAINT instructor_creation_unique UNIQUE (created_by, creation_key),
    ADD CONSTRAINT instructor_creation_complete
        CHECK (num_nonnulls(created_by, creation_key, creation_hash) IN (0, 3));

CREATE INDEX instructor_name_id_idx ON edu.instructor (name, id);

GRANT SELECT (region, education, school, note, version, created_by, creation_key, creation_hash)
    ON TABLE edu.instructor TO edu_app;
GRANT INSERT (id, name, primary_skill, region, education, school, note, active, version,
              created_by, creation_key, creation_hash, updated_by, updated_at)
    ON TABLE edu.instructor TO edu_app;
GRANT UPDATE (name, primary_skill, region, education, school, note, active, version, updated_by, updated_at)
    ON TABLE edu.instructor TO edu_app;
GRANT SELECT (instructor_id, skill), INSERT (instructor_id, skill), DELETE
    ON TABLE edu.instructor_skill TO edu_app;
