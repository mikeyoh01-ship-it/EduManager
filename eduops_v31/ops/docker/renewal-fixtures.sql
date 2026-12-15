-- Disposable V51 fixture. Do not insert any tasks: only the application scheduler may create them.
INSERT INTO edu.education_year(business_year)
VALUES (extract(year FROM now() AT TIME ZONE 'Asia/Seoul')::integer) ON CONFLICT DO NOTHING;
INSERT INTO edu.organization(id,name) VALUES ('10000000-0000-4000-8000-000000000001','QA renewals');
INSERT INTO edu.employee_scope(user_id,organization_id)
SELECT id,'10000000-0000-4000-8000-000000000001' FROM edu.employee_user
WHERE login_id IN ('staffqa','financeqa');
WITH clock AS (SELECT (now() AT TIME ZONE 'Asia/Seoul')::date AS today)
INSERT INTO edu.platform_contract(organization_id,business_year,service_name,end_date,status,owner_id)
SELECT '10000000-0000-4000-8000-000000000001',extract(year FROM today)::integer,
       label,today+days,state,u.id
FROM clock CROSS JOIN edu.employee_user u CROSS JOIN (VALUES
    ('QA D60',60,'CONFIRMED'), ('QA D30',30,'CONFIRMED'), ('QA D07',7,'CONFIRMED'),
    ('QA D61',61,'CONFIRMED'), ('QA past',-1,'CONFIRMED'),
    ('QA cancelled',7,'CANCELLED'), ('QA unknown',NULL,'CONFIRMED')
) samples(label,days,state)
WHERE u.login_id='staffqa';
