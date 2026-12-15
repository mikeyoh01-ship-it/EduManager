-- Temporary V51 database created by verify-images.ps1 only.
INSERT INTO edu.organization(id,name) VALUES ('10000000-0000-4000-8000-000000000001','QA organization');
INSERT INTO edu.employee_scope(user_id,organization_id)
SELECT id,'10000000-0000-4000-8000-000000000001' FROM edu.employee_user WHERE login_id LIKE '%qa';
INSERT INTO edu.course_master(id,code,active) VALUES ('10000000-0000-4000-8000-000000000002','QA-MASTER',true);
INSERT INTO edu.course_revision(id,course_id,revision_no,name)
VALUES ('10000000-0000-4000-8000-000000000003','10000000-0000-4000-8000-000000000002',1,'QA created');
INSERT INTO edu.course_run(id,organization_id,course_name,business_year,season_code,status,revenue)
VALUES ('10000000-0000-4000-8000-000000000004','10000000-0000-4000-8000-000000000001','QA baseline',2026,'WINTER','CONFIRMED',732491);
INSERT INTO edu.course_session(id,run_id,start_at,end_at,title,created_by,updated_by)
SELECT '10000000-0000-4000-8000-000000000005','10000000-0000-4000-8000-000000000004',
       '2026-01-12 09:00+09','2026-01-12 10:00+09','QA session',id,id
FROM edu.employee_user WHERE login_id='reviewqa';
