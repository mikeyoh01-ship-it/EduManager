-- Run with psql -XqAt -v ON_ERROR_STOP=1 on each frozen V51 copy.
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL search_path = pg_catalog;
-- Keep accounting stages separate. Counts distinguish missing amounts from zero.
WITH amounts AS (
    SELECT 'instructor_payment' AS source, p.status, m.field, m.amount
    FROM edu.instructor_payment p
    CROSS JOIN LATERAL (VALUES
        ('base_fee', p.base_fee), ('material_fee', p.material_fee),
        ('other_amount', p.other_amount), ('reimbursed_amount', p.reimbursed_amount),
        ('withholding_base', p.withholding_base), ('supply_amount', p.supply_amount),
        ('source_net', p.source_net),
        ('gross_amount', p.gross_amount), ('net_expected', p.net_expected),
        ('actual_paid', p.actual_paid), ('income_tax', p.income_tax),
        ('local_tax', p.local_tax), ('vat_amount', p.vat_amount)
    ) m(field, amount)
    UNION ALL
    SELECT 'tax_remittance', r.status, m.field, m.amount
    FROM edu.tax_remittance r
    CROSS JOIN LATERAL (VALUES
        ('income_tax', r.income_tax), ('local_tax', r.local_tax)
    ) m(field, amount)
    UNION ALL
    SELECT 'payment', status, 'amount', amount FROM edu.payment
    UNION ALL
    SELECT 'payment_allocation', NULL, 'amount', amount FROM edu.payment_allocation
    UNION ALL
    SELECT 'payable', NULL, 'amount', amount FROM edu.payable
)
SELECT source COLLATE "C", to_json(status COLLATE "C")::text, field COLLATE "C",
       count(*), count(amount), sum(amount)
FROM amounts
GROUP BY source COLLATE "C", status COLLATE "C", field COLLATE "C"
ORDER BY 1, to_json(status COLLATE "C")::text COLLATE "C", 3;
COMMIT;
