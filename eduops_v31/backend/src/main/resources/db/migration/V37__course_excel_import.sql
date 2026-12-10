CREATE TABLE edu.course_excel_import (
    id uuid PRIMARY KEY,
    actor_id uuid NOT NULL REFERENCES edu.employee_user(id),
    file_hash varchar(64) NOT NULL,
    schema_version integer NOT NULL,
    expires_at timestamptz NOT NULL,
    registered_count integer CHECK (registered_count BETWEEN 1 AND 1000)
);

CREATE UNIQUE INDEX course_excel_import_committed_hash
    ON edu.course_excel_import (file_hash) WHERE registered_count IS NOT NULL;

GRANT SELECT, INSERT ON edu.course_excel_import TO edu_app;
GRANT UPDATE (registered_count) ON edu.course_excel_import TO edu_app;
