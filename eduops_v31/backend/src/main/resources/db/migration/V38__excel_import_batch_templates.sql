ALTER TABLE edu.course_excel_import RENAME TO excel_import_batch;
ALTER TABLE edu.excel_import_batch ADD COLUMN template text NOT NULL DEFAULT 'COURSES';

DROP INDEX edu.course_excel_import_committed_hash;
CREATE UNIQUE INDEX excel_import_batch_committed_hash
    ON edu.excel_import_batch (template, file_hash) WHERE registered_count IS NOT NULL;

-- Keep the V37 course endpoint usable during deployment or application rollback.
CREATE VIEW edu.course_excel_import AS
SELECT id, actor_id, file_hash, schema_version, expires_at, registered_count
FROM edu.excel_import_batch WHERE template = 'COURSES'
WITH LOCAL CHECK OPTION;

GRANT SELECT, INSERT ON edu.course_excel_import TO edu_app;
GRANT UPDATE (registered_count) ON edu.course_excel_import TO edu_app;
