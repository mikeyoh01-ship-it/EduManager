WITH expected(contract,days,owner,state) AS (VALUES
    ('QA D60',60,'staffqa','PLANNED'),
    ('QA D30',60,'staffqa','PLANNED'), ('QA D30',30,'staffqa','PLANNED'),
    ('QA D07',60,'staffqa','COMPLETED'),
    ('QA D07',30,'financeqa','PLANNED'), ('QA D07',7,'financeqa','PLANNED')
), actual AS (
    SELECT p.service_name,t.renewal_lead_days,u.login_id,t.status,t.id,
           t.due_date=p.end_date-t.renewal_lead_days AND t.renewal_end_date=p.end_date AS dates_ok
    FROM edu.task t JOIN edu.platform_contract p ON p.id=t.platform_contract_id
    LEFT JOIN edu.employee_user u ON u.id=t.owner_id
    WHERE t.task_type='PLATFORM_RENEWAL_NOTICE'
)
SELECT (SELECT count(*)=6 FROM actual)
   AND (SELECT count(*)=6 FROM expected e JOIN actual a ON e.contract=a.service_name
        AND e.days=a.renewal_lead_days AND e.owner=a.login_id AND e.state=a.status AND a.dates_ok)
   AND (SELECT count(*)=1 FROM edu.audit_event log JOIN actual a ON log.target_id=a.id::text
        WHERE a.status='COMPLETED' AND log.actor_login_id='staffqa' AND log.action='TASK_STATUS_UPDATE'
        AND log.outcome='SUCCESS');
