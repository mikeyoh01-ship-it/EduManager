ALTER TABLE edu.course_master ADD COLUMN creation_key UUID;
ALTER TABLE edu.course_master ADD CONSTRAINT uq_course_master_created_by_key UNIQUE (created_by, creation_key);

GRANT USAGE ON SCHEMA edu TO edu_app;
REVOKE ALL PRIVILEGES ON TABLE edu.course_master FROM edu_app;
REVOKE ALL PRIVILEGES ON TABLE edu.course_revision FROM edu_app;
REVOKE ALL PRIVILEGES ON TABLE edu.course_alias FROM edu_app;
GRANT SELECT (id, code, active, review_status, version, created_by, creation_key)
    ON TABLE edu.course_master TO edu_app;
GRANT INSERT (id, code, created_by, creation_key) ON TABLE edu.course_master TO edu_app;
GRANT UPDATE (active, version) ON TABLE edu.course_master TO edu_app;
GRANT SELECT (id, course_id, revision_no, name, category, default_hours, delivery_mode,
    textbook_note, objective, curriculum, created_at, created_by) ON TABLE edu.course_revision TO edu_app;
GRANT INSERT (id, course_id, revision_no, name, category, default_hours, delivery_mode,
    textbook_note, objective, curriculum, created_by) ON TABLE edu.course_revision TO edu_app;
GRANT USAGE, SELECT ON SEQUENCE edu.course_code_seq TO edu_app;
GRANT SELECT (course_id, alias) ON TABLE edu.course_alias TO edu_app;
GRANT INSERT (course_id, alias) ON TABLE edu.course_alias TO edu_app;
GRANT DELETE ON TABLE edu.course_alias TO edu_app;
