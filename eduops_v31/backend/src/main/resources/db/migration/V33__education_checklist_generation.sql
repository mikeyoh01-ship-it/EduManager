GRANT INSERT (run_id) ON TABLE edu.task TO edu_app;
GRANT SELECT (dedup_key) ON TABLE edu.task TO edu_app;
GRANT UPDATE (due_date, owner_id) ON TABLE edu.task TO edu_app;
