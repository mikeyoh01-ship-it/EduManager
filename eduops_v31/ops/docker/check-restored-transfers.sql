-- Scope the ledger to the new payment. Existing tax cases have their own allocations.
WITH draft AS (
    SELECT * FROM edu.instructor_payment WHERE purpose='QA-Restore-Edited'
), allocations AS (
    SELECT d.id, d.net_expected, b.amount AS due, a.payment_id, a.amount AS allocated
    FROM draft d JOIN edu.payable b ON b.instructor_payment_id=d.id
    JOIN edu.payment_allocation a ON a.payable_id=b.id
), ledger AS (
    SELECT a.*, p.amount, r.id AS reversal, r.amount AS cancelled, r.reversed_payment_id
    FROM allocations a JOIN edu.payment p ON p.id=a.payment_id
    JOIN edu.instructor_transfer_confirmation c ON c.payment_id=p.id AND c.instructor_payment_id=a.id
    JOIN edu.instructor_transfer_reversal x ON x.original_id=p.id
    JOIN edu.payment r ON r.id=x.reversal_id
), remittance AS (
    SELECT t.* FROM edu.tax_remittance t JOIN draft d ON t.instructor_payment_id=d.id
), events AS (
    SELECT e.step, e.payment_version, u.login_id FROM edu.instructor_remittance_event e
    JOIN remittance t ON e.remittance_id=t.id AND e.instructor_payment_id=t.instructor_payment_id
    JOIN edu.employee_user u ON u.id=e.actor_id
), audit AS (
    SELECT a.action, a.actor_login_id FROM edu.audit_event a JOIN draft d ON a.target_id=d.id::text
    WHERE a.target_type='INSTRUCTOR_PAYMENT' AND a.outcome='SUCCESS'
)
SELECT (SELECT count(*)=1 AND bool_and(status='APPROVED' AND version=10 AND actual_paid IS NULL
           AND paid_at IS NULL AND net_expected=base_fee-3000 AND base_fee IN (120000,130000)) FROM draft)
   AND (SELECT count(*)=2 FROM allocations)
   AND (SELECT count(*)=2 FROM edu.instructor_transfer_confirmation WHERE instructor_payment_id IN (SELECT id FROM draft))
   AND (SELECT count(*)=2 AND count(DISTINCT payment_id)=2 AND count(DISTINCT reversal)=2
           AND count(*) FILTER (WHERE amount=50000)=1 AND sum(amount)=max(net_expected)
           AND sum(allocated-cancelled)=0
           AND bool_and(due=net_expected AND allocated=amount AND cancelled=amount AND reversed_payment_id=payment_id)
        FROM ledger)
   -- The API flags the changed payment for review while the original paid record remains intact.
   AND (SELECT count(*)=1 AND bool_and(status='PAID' AND income_tax=2000 AND local_tax=1000
           AND filed_at IS NOT NULL AND paid_at IS NOT NULL AND filed_at<=paid_at) FROM remittance)
   AND (SELECT count(*)=2 AND count(DISTINCT step)=2
           AND bool_and(step IN ('FILE','PAY') AND payment_version=8 AND login_id='financeqa') FROM events)
   AND (SELECT count(*)=13
           AND count(*) FILTER (WHERE action='INSTRUCTOR_PAYMENT_TAX_FILE' AND actor_login_id='financeqa')=1
           AND count(*) FILTER (WHERE action='INSTRUCTOR_PAYMENT_TAX_PAY' AND actor_login_id='financeqa')=1
           AND count(*) FILTER (WHERE action='INSTRUCTOR_PAYMENT_CONFIRM_TRANSFER' AND actor_login_id='financeqa')=2
           AND count(*) FILTER (WHERE action='INSTRUCTOR_PAYMENT_REVERSE_TRANSFER' AND actor_login_id='financeqa')=2
        FROM audit);
