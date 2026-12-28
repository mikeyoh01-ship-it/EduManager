-- Aggregate precheck only. A matching assignment does not prove receipt.
WITH clock AS (
    SELECT (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::date AS business_date
), milestones(days) AS (VALUES (60), (30), (7)),
expected AS (
    SELECT pc.id, pc.owner_id, pc.end_date, m.days
    FROM edu.platform_contract pc CROSS JOIN milestones m CROSS JOIN clock c
    WHERE pc.end_date BETWEEN c.business_date AND c.business_date + m.days
      AND UPPER(BTRIM(COALESCE(pc.status, ''))) NOT IN (
          'CANCELLED', 'CANCELED', 'TERMINATED', 'EXPIRED', 'COMPLETED', 'CLOSED',
          '취소', '해지', '만료', '종료', '완료', '계약 취소', '계약 해지', '계약 종료'
      )
), checks AS (
    SELECT e.days,
           CASE
               WHEN t.platform_contract_id IS NULL THEN 'missing'
               WHEN t.due_date IS DISTINCT FROM e.end_date - e.days THEN 'wrong_date'
               WHEN t.status = 'COMPLETED' THEN 'completed'
               WHEN t.status IS NULL OR t.status NOT IN ('UNKNOWN', 'PLANNED', 'IN_PROGRESS') THEN 'other'
               WHEN e.owner_id IS NULL OR t.owner_id IS NULL THEN 'unassigned'
               WHEN t.owner_id <> e.owner_id THEN 'wrong_owner'
               ELSE 'assigned'
           END AS outcome
    FROM expected e LEFT JOIN edu.task t
      ON t.platform_contract_id = e.id AND t.task_type = 'PLATFORM_RENEWAL_NOTICE'
     AND t.renewal_end_date = e.end_date AND t.renewal_lead_days = e.days
)
SELECT c.business_date, m.days AS lead_days, count(k.outcome) AS expected,
       count(*) FILTER (WHERE outcome = 'assigned') AS assigned,
       count(*) FILTER (WHERE outcome = 'completed') AS completed,
       count(*) FILTER (WHERE outcome = 'missing') AS missing,
       count(*) FILTER (WHERE outcome = 'unassigned') AS unassigned,
       count(*) FILTER (WHERE outcome = 'wrong_owner') AS wrong_owner,
       count(*) FILTER (WHERE outcome = 'wrong_date') AS wrong_date,
       count(*) FILTER (WHERE outcome = 'other') AS other_status
FROM clock c CROSS JOIN milestones m LEFT JOIN checks k USING (days)
GROUP BY c.business_date, m.days ORDER BY m.days DESC;
