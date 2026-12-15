-- One isolated draft, two original transfers and two matching reversal records.
WITH draft AS (
    SELECT ip.* FROM edu.instructor_payment ip WHERE ip.purpose='QA workflow'
), ledger AS (
    SELECT p.id, p.amount, a.amount AS allocated, r.amount AS cancelled,
           r.reversed_payment_id AS original, d.amount AS due
    FROM draft ip
    JOIN edu.payable d ON d.instructor_payment_id=ip.id
    JOIN edu.payment_allocation a ON a.payable_id=d.id
    JOIN edu.payment p ON p.id=a.payment_id
    JOIN edu.instructor_transfer_confirmation c ON c.payment_id=p.id AND c.instructor_payment_id=ip.id
    JOIN edu.instructor_transfer_reversal x ON x.original_id=p.id
    JOIN edu.payment r ON r.id=x.reversal_id
), expected(action,actor,n) AS (
    VALUES ('DRAFT_CREATE','staffqa',1), ('DRAFT_UPDATE','financeqa',1),
           ('SUBMIT','staffqa',1), ('REVIEW','financeqa',1),
           ('TAX_REVIEW_ATTACH','financeqa',1), ('ACCOUNT_LINK','financeqa',1),
           ('APPROVE','approverqa',1), ('CONFIRM_TRANSFER','financeqa',2),
           ('REVERSE_TRANSFER','financeqa',2)
), actual AS (
    SELECT a.action, a.actor_login_id, count(*) AS n
    FROM edu.audit_event a JOIN draft ip ON a.target_id=ip.id::text
    WHERE a.target_type='INSTRUCTOR_PAYMENT' AND a.outcome='SUCCESS'
    GROUP BY a.action,a.actor_login_id
)
SELECT (SELECT count(*)=1 AND bool_and(status='APPROVED' AND version=10 AND actual_paid IS NULL
             AND paid_at IS NULL AND net_expected=117000 AND approved_by<>requested_by) FROM draft)
   AND (SELECT count(*)=3 AND count(DISTINCT action)=3 FROM edu.instructor_payment_transition
        WHERE payment_id IN (SELECT id FROM draft))
   AND (SELECT count(*)=2 AND sum(amount)=117000 AND sum(allocated-cancelled)=0
        AND bool_and(due=117000 AND allocated=amount AND cancelled=amount AND original=id) FROM ledger)
   AND (SELECT count(*)=4 FROM edu.payment)
   AND (SELECT count(*)=2 FROM edu.payment_allocation)
   AND NOT EXISTS (
       SELECT 1 FROM expected e FULL JOIN actual a
       ON a.action='INSTRUCTOR_PAYMENT_' || e.action AND a.actor_login_id=e.actor
       WHERE e.n IS DISTINCT FROM a.n
   );
