-- One submission on the promoted timeline, including after the second PITR and replay.
WITH followup AS (
    SELECT id, status, version, base_fee FROM edu.instructor_payment WHERE purpose='QA-Followup'
), transitions AS (
    SELECT t.action, t.prior_version, u.login_id FROM edu.instructor_payment_transition t
    JOIN followup f ON f.id=t.payment_id JOIN edu.employee_user u ON u.id=t.actor_id
), audit AS (
    SELECT a.action, a.actor_login_id FROM edu.audit_event a JOIN followup f ON a.target_id=f.id::text
    WHERE a.target_type='INSTRUCTOR_PAYMENT' AND a.outcome='SUCCESS'
)
SELECT (SELECT count(*)=1 AND bool_and(status='SUBMITTED' AND version=2 AND base_fee=140000) FROM followup)
   AND (SELECT count(*)=1 AND bool_and(action='SUBMIT' AND prior_version=1 AND login_id='staffqa') FROM transitions)
   AND (SELECT count(*)=3
           AND count(*) FILTER (WHERE action='INSTRUCTOR_PAYMENT_DRAFT_CREATE' AND actor_login_id='staffqa')=1
           AND count(*) FILTER (WHERE action='INSTRUCTOR_PAYMENT_DRAFT_UPDATE' AND actor_login_id='financeqa')=1
           AND count(*) FILTER (WHERE action='INSTRUCTOR_PAYMENT_SUBMIT' AND actor_login_id='staffqa')=1
        FROM audit);
