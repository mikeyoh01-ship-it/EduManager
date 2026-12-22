-- Only used with the synthetic, isolated TaxReview database.
-- Fixed fixture-v27 expectations, independent of values returned by the API.
WITH expected(n,mode,base,income,local_tax,supply,vat,expenses,gross,net) AS (VALUES
    (1,'PERSON_33',   1000000,30000,3000,   NULL,     0,    0,1000000, 967000),
    (2,'PERSON_88',   1000000,80000,8000,   NULL,     0,    0,1000000, 912000),
    (3,'VAT_EXTRA',         0,    0,   0,1000000,100000,    0,1100000,1100000),
    (4,'VAT_INCLUDED',      0,    0,   0, 909091, 90909,    0,1000000,1000000),
    (5,'EXEMPT',            0,    0,   0,   NULL,     0,    0,1000000,1000000),
    (6,'VAT_EXTRA',         0,    0,   0,1000000,100000,15000,1115000,1115000),
    (7,'PERSON_33',   1000333,30009,3000,   NULL,     0,  333,1000333, 967324),
    (8,'PERSON_33',   1000334,30010,3001,   NULL,     0,  334,1000334, 967323),
    (9,'PERSON_33',   1000000,30000,3000,   NULL,     0,  334,1000334, 967334)
), cases AS (
    SELECT * FROM edu.instructor_payment WHERE purpose LIKE 'QA tax %'
), records AS (
    SELECT t.*,ip.purpose,ip.status AS payment_status,ip.version,
           ROW(t.income_tax,t.local_tax) IS NOT DISTINCT FROM ROW(ip.income_tax,ip.local_tax) AS taxes_match
    FROM edu.tax_remittance t JOIN cases ip ON ip.id=t.instructor_payment_id
), events AS (
    SELECT e.*,u.login_id FROM edu.instructor_remittance_event e
    JOIN records t ON t.id=e.remittance_id AND t.instructor_payment_id=e.instructor_payment_id
    JOIN edu.employee_user u ON u.id=e.actor_id
)
SELECT (SELECT count(*)=9 AND count(DISTINCT purpose)=9 AND count(DISTINCT tax_mode)=5
        AND bool_and(gross_amount-income_tax-local_tax=net_expected) FROM cases)
   AND NOT EXISTS (
       SELECT 1 FROM expected e LEFT JOIN cases c ON c.purpose='QA tax ' || e.n
       WHERE ROW(c.tax_mode::text,c.base_fee,c.material_fee,c.other_amount,c.withholding_base,
                 c.income_tax,c.local_tax,c.supply_amount,c.vat_amount,c.reimbursed_amount,
                 c.gross_amount,c.net_expected)
             IS DISTINCT FROM
             ROW(e.mode,900000,70000,30000,e.base,e.income,e.local_tax,e.supply,e.vat,e.expenses,e.gross,e.net)
   )
   AND (SELECT count(*)=9 AND count(DISTINCT payment_id)=9 FROM edu.instructor_payment_tax_review
        WHERE payment_id IN (SELECT id FROM cases))
   AND NOT EXISTS (
       SELECT 1 FROM cases c
       JOIN edu.instructor_payment_tax_review r ON r.payment_id=c.id
       JOIN edu.employee_user reviewer ON reviewer.id=r.reviewer_id
       WHERE reviewer.login_id <> 'financeqa' OR r.tax_rule_version <> 'fixture-v27'
          OR r.evidence_ref <> 'qa-tax-' || split_part(c.purpose, ' ', 3)
          OR ROW(c.tax_mode, c.tax_rule_version, c.withholding_base, c.income_tax, c.local_tax,
                 c.supply_amount, c.vat_amount, c.gross_amount, c.net_expected)
             IS DISTINCT FROM
             ROW(r.tax_mode, r.tax_rule_version, r.withholding_base, r.income_tax, r.local_tax,
                 r.supply_amount, r.vat_amount, r.gross_amount, r.net_expected)
   )
   AND (SELECT count(*)=2 AND sum(income_tax)=110000 AND sum(local_tax)=11000
        AND bool_and(taxes_match AND status='PAID' AND paid_at IS NOT NULL AND filed_at<=paid_at)
        AND count(*) FILTER (WHERE purpose='QA tax 1' AND payment_status='PAID' AND version=7)=1
        AND count(*) FILTER (WHERE purpose='QA tax 2' AND payment_status='APPROVED' AND version=8)=1
        FROM records)
   AND (SELECT count(*)=4 AND count(DISTINCT (instructor_payment_id,step))=4
        AND bool_and(login_id='financeqa' AND payment_version=7) FROM events)
   AND (SELECT count(*)=4 AND count(DISTINCT (target_id,action))=4
        AND bool_and(actor_login_id='financeqa') FROM edu.audit_event
        WHERE target_id IN (SELECT instructor_payment_id::text FROM records) AND outcome='SUCCESS'
        AND action IN ('INSTRUCTOR_PAYMENT_TAX_FILE','INSTRUCTOR_PAYMENT_TAX_PAY'));
