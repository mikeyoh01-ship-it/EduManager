-- Isolated synthetic draft created after restore. No transfer should occur.
WITH draft AS (
    SELECT * FROM edu.instructor_payment WHERE purpose LIKE 'QA-Restore%'
), expected(action, actor, prior_version) AS (
    VALUES ('DRAFT_CREATE','staffqa',NULL), ('DRAFT_UPDATE','financeqa',NULL),
           ('SUBMIT','staffqa',1), ('REVIEW','financeqa',2),
           ('TAX_REVIEW_ATTACH','financeqa',NULL), ('ACCOUNT_LINK','financeqa',NULL),
           ('APPROVE','approverqa',5)
), transitions AS (
    SELECT t.action::text, u.login_id, t.prior_version
    FROM edu.instructor_payment_transition t JOIN draft d ON d.id=t.payment_id
    JOIN edu.employee_user u ON u.id=t.actor_id
), audit AS (
    SELECT a.action, a.actor_login_id
    FROM edu.audit_event a JOIN draft d ON a.target_id=d.id::text
    WHERE a.target_type='INSTRUCTOR_PAYMENT' AND a.outcome='SUCCESS'
)
SELECT (SELECT count(*)=1 FROM draft)
   AND EXISTS (SELECT 1 FROM draft d JOIN edu.employee_user u ON u.id=d.approved_by
       WHERE d.purpose='QA-Restore-Edited' AND d.version=6 AND d.status='APPROVED'
         AND d.base_fee IN (120000,130000) AND d.gross_amount=d.base_fee AND d.net_expected=d.base_fee-3000
         AND u.login_id='approverqa' AND d.approved_by<>d.requested_by
         AND d.actual_paid IS NULL AND d.paid_at IS NULL)
   AND (SELECT count(*)=3 FROM transitions)
   AND NOT EXISTS (SELECT * FROM expected WHERE prior_version IS NOT NULL EXCEPT SELECT * FROM transitions)
   AND (SELECT count(*)=7 FROM audit)
   AND NOT EXISTS (SELECT 'INSTRUCTOR_PAYMENT_' || action, actor FROM expected EXCEPT SELECT * FROM audit);
