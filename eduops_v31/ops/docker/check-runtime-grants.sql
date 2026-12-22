-- Connect as the runtime login on the disposable image verification database.
SELECT current_user = 'edu_app'
   AND session_user = current_user
   AND (SELECT count(*) = 3 AND bool_and(
            NOT (rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls)
            AND rolcanlogin = (rolname <> 'edu_owner'))
        FROM pg_roles WHERE rolname IN ('edu_owner','edu_migrate','edu_app'))
   AND pg_has_role('edu_migrate','edu_owner','SET')
   AND NOT pg_has_role('edu_migrate','edu_owner','USAGE')
   AND NOT EXISTS (SELECT FROM pg_roles WHERE rolname <> current_user
                   AND pg_has_role(current_user,oid,'MEMBER'))
   AND NOT has_database_privilege(current_database(),'CREATE')
   AND NOT has_schema_privilege('public','CREATE')
   AND NOT has_schema_privilege('edu','CREATE')
   AND has_schema_privilege('edu','USAGE')
   AND NOT has_table_privilege('edu.flyway_schema_history','INSERT,UPDATE,DELETE,TRUNCATE')
   AND NOT has_any_column_privilege('edu.flyway_schema_history','INSERT,UPDATE')
   AND NOT has_table_privilege('edu.audit_event','UPDATE,DELETE,TRUNCATE')
   AND NOT has_any_column_privilege('edu.audit_event','UPDATE')
   AND has_table_privilege('edu.audit_event','INSERT')
   AND has_column_privilege('edu.course_run','settlement_status','UPDATE')
   AND has_column_privilege('edu.course_run','invoice_status','SELECT')
   AND NOT EXISTS (SELECT FROM pg_class WHERE relnamespace='edu'::regnamespace
                   AND (relowner=current_user::regrole OR
                        (relkind IN ('r','p') AND has_table_privilege(oid,'TRUNCATE'))));
