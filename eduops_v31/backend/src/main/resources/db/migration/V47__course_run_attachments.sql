CREATE INDEX attachment_course_run_idx ON edu.attachment (owner_id, created_at DESC, id)
    WHERE owner_type = 'COURSE_RUN';
GRANT SELECT, INSERT ON edu.attachment TO edu_app;
