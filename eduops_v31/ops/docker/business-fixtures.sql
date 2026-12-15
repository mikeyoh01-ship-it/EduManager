-- Synthetic records only. Applied after role-fixtures.sql in an isolated database.
INSERT INTO edu.supplier(id,name) VALUES ('10000000-0000-4000-8000-000000000006','QA supplier');
INSERT INTO edu.book(id,title,active) VALUES ('10000000-0000-4000-8000-000000000007','QA workbook',true);
INSERT INTO edu.instructor(id,name) VALUES ('10000000-0000-4000-8000-000000000008','QA tutor');
INSERT INTO edu.assignment(run_id,instructor_id,fee_unit)
VALUES ('10000000-0000-4000-8000-000000000004','10000000-0000-4000-8000-000000000008','TOTAL');
INSERT INTO edu.payee(id,instructor_id,type,legal_name)
VALUES ('10000000-0000-4000-8000-000000000009','10000000-0000-4000-8000-000000000008','PERSON','QA recipient');
