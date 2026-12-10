ALTER TABLE edu.course_run ADD COLUMN creation_key UUID;
ALTER TABLE edu.course_run ADD CONSTRAINT uq_course_run_created_by_key UNIQUE (created_by, creation_key);

-- Initialize the documented standard seasons for the current and following business year.
WITH years AS (
    SELECT EXTRACT(YEAR FROM CURRENT_DATE)::smallint AS business_year
    UNION ALL SELECT (EXTRACT(YEAR FROM CURRENT_DATE)::int + 1)::smallint
)
INSERT INTO edu.education_year (business_year)
SELECT business_year FROM years ON CONFLICT DO NOTHING;

WITH years AS (
    SELECT EXTRACT(YEAR FROM CURRENT_DATE)::smallint AS business_year
    UNION ALL SELECT (EXTRACT(YEAR FROM CURRENT_DATE)::int + 1)::smallint
), seasons AS (
    SELECT business_year, 'WINTER'::text AS season_code, make_date(business_year::int, 1, 1) AS start_date,
           make_date(business_year::int, 3, 1) - 1 AS end_date, 1::smallint AS sort_order FROM years
    UNION ALL SELECT business_year, 'FIRST_HALF', make_date(business_year::int, 3, 1), make_date(business_year::int, 5, 31), 2::smallint FROM years
    UNION ALL SELECT business_year, 'SUMMER', make_date(business_year::int, 6, 1), make_date(business_year::int, 8, 31), 3::smallint FROM years
    UNION ALL SELECT business_year, 'SECOND_HALF', make_date(business_year::int, 9, 1), make_date(business_year::int, 12, 31), 4::smallint FROM years
    UNION ALL SELECT business_year, 'UNCLASSIFIED', NULL::date, NULL::date, 5::smallint FROM years
)
INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
SELECT business_year, season_code, start_date, end_date, sort_order FROM seasons
ON CONFLICT (business_year, season_code) DO NOTHING;

GRANT USAGE ON SCHEMA edu TO edu_app;
GRANT SELECT (id, active, name) ON TABLE edu.organization TO edu_app;
GRANT SELECT (business_year, season_code, sort_order) ON TABLE edu.education_season TO edu_app;
GRANT SELECT (group_code, code, name, active) ON TABLE edu.common_code TO edu_app;
REVOKE ALL PRIVILEGES ON TABLE edu.course_run FROM edu_app;
GRANT SELECT (id, active, version) ON TABLE edu.course_master TO edu_app;
GRANT SELECT (id, course_id, revision_no, name, default_hours, delivery_mode, textbook_note, objective, curriculum)
    ON TABLE edu.course_revision TO edu_app;
GRANT SELECT (user_id, organization_id) ON TABLE edu.employee_scope TO edu_app;
GRANT SELECT (id, organization_id, course_id, revision_id, course_name, business_year, season_code, start_date,
    end_date, schedule_status, time_slot, lecture_hours, headcount, delivery_mode, textbook_note, status, version,
    revenue, contracted_instructor_fee, planned_book_cost, owner_id, created_by, creation_key, deleted_at)
    ON TABLE edu.course_run TO edu_app;
GRANT INSERT (id, organization_id, course_id, revision_id, course_name, business_year, season_code, start_date,
    end_date, schedule_status, time_slot, lecture_hours, headcount, delivery_mode, textbook_note, objective_snapshot,
    curriculum_snapshot, owner_id, created_by, updated_by, creation_key) ON TABLE edu.course_run TO edu_app;
GRANT UPDATE (organization_id, business_year, season_code, start_date, end_date, schedule_status, time_slot,
    lecture_hours, headcount, status, version, updated_at, updated_by) ON TABLE edu.course_run TO edu_app;
