-- psql only. Run in a new, private directory against the acceptance database.
\set ON_ERROR_STOP on
\encoding UTF8
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
-- Map synthetic case codes to payment UUIDs. Reject duplicates on either side.
WITH selected AS (
    SELECT * FROM json_to_recordset(:'cases'::json) AS x(code text, payment uuid)
)
SELECT count(*) > 0 AND count(*) = count(DISTINCT code)
       AND count(*) = count(DISTINCT payment)
       AND count(*) = count(p.id)
       AND bool_and(code ~ '^[A-Za-z0-9_-]+$') AS valid_map
FROM selected LEFT JOIN edu.instructor_payment p ON p.id = selected.payment
\gset
\if :valid_map
COPY (
    SELECT s.code AS "case", r.tax_mode AS "taxMode", r.tax_rule_version AS "taxRuleVersion",
           r.withholding_base AS "withholdingBase", r.income_tax AS "incomeTax",
           r.local_tax AS "localTax", r.supply_amount AS "supplyAmount",
           r.vat_amount AS "vatAmount", r.gross_amount AS "grossAmount", r.net_expected AS "netExpected"
    FROM json_to_recordset(:'cases'::json) AS s(code text, payment uuid)
    JOIN LATERAL (
        SELECT tax_mode, tax_rule_version, withholding_base, income_tax, local_tax,
               supply_amount, vat_amount, gross_amount, net_expected
        FROM edu.instructor_payment_tax_review WHERE payment_id = s.payment
        ORDER BY payment_version DESC LIMIT 1
    ) r ON true
    ORDER BY s.code
) TO STDOUT WITH (FORMAT csv, HEADER)
\g review.csv
COPY (
    SELECT s.code AS "case", p.tax_mode AS "taxMode", p.tax_rule_version AS "taxRuleVersion",
           p.withholding_base AS "withholdingBase", p.income_tax AS "incomeTax",
           p.local_tax AS "localTax", p.reimbursed_amount AS "reimbursedAmount",
           p.supply_amount AS "supplyAmount", p.vat_amount AS "vatAmount",
           p.gross_amount AS "grossAmount", p.net_expected AS "netExpected",
           p.base_fee AS "baseFee", p.material_fee AS "materialFee", p.other_amount AS "otherAmount"
    FROM json_to_recordset(:'cases'::json) AS s(code text, payment uuid)
    JOIN edu.instructor_payment p ON p.id = s.payment
    ORDER BY s.code
) TO STDOUT WITH (FORMAT csv, HEADER)
\g ledger.csv
\else
    DO $$ BEGIN RAISE EXCEPTION 'Invalid or duplicate payment case mapping'; END $$;
\endif
COMMIT;
