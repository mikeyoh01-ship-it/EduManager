\set VERBOSITY terse
BEGIN ISOLATION LEVEL REPEATABLE READ;

\if :apply
-- Acquire before the first persistent read. Abort instead of waiting behind a live writer.
LOCK TABLE edu.employee_user, edu.user_role, edu.payment, edu.payable, edu.payment_allocation,
    edu.book_order, edu.book_order_item, edu.return_item, edu.book_payment,
    edu.book_payment_import_batch, edu.book_payment_import_item IN SHARE ROW EXCLUSIVE MODE NOWAIT;
\endif

CREATE TEMP TABLE import_settings (
    batch_id uuid NOT NULL,
    source_sha256 text NOT NULL CHECK (source_sha256 ~ '^[0-9a-f]{64}$'),
    mapping_sha256 text NOT NULL CHECK (mapping_sha256 ~ '^[0-9a-f]{64}$'),
    approver uuid NOT NULL,
    approved_ledger_sha256 text CHECK (approved_ledger_sha256 ~ '^[0-9a-f]{64}$'),
    expected_count integer NOT NULL CHECK (expected_count BETWEEN 1 AND 10000),
    expected_total numeric NOT NULL CHECK (expected_total > 0 AND scale(expected_total) = 0)
) ON COMMIT DROP;

INSERT INTO import_settings
VALUES (:'batch_id', :'source_sha256', :'mapping_sha256', :'approver',
    NULLIF(:'approved_ledger_sha256', ''), :'expected_count', :'expected_total');

CREATE TEMP TABLE approved_mapping (
    payment_id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    source_locator text NOT NULL UNIQUE CHECK (source_locator ~ '^[1-9][0-9]{0,4}:[1-9][0-9]{0,8}$'),
    source_amount numeric CHECK (source_amount > 0 AND scale(source_amount) = 0)
) ON COMMIT DROP;

\if :amounts
\copy approved_mapping FROM pstdin WITH (FORMAT csv, HEADER MATCH)
\else
\copy approved_mapping (payment_id, organization_id, source_locator) FROM pstdin WITH (FORMAT csv, HEADER MATCH)
\endif

CREATE TEMP VIEW ledger_snapshot AS
SELECT encode(sha256(convert_to(COALESCE(string_agg(
    jsonb_build_array(mapping.payment_id, payment.amount, EXTRACT(EPOCH FROM payment.paid_at), payment.status,
        payment.reversed_payment_id, allocations.details)::text, E'\n' ORDER BY mapping.payment_id), ''), 'UTF8')), 'hex') AS fingerprint,
    COALESCE(SUM(allocations.total), 0) AS allocated_total
FROM approved_mapping mapping
LEFT JOIN edu.payment payment ON payment.id = mapping.payment_id
LEFT JOIN LATERAL (
    SELECT jsonb_agg(jsonb_build_array(payable.id, payable.book_order_id, allocation.amount)
        ORDER BY payable.id) AS details, SUM(allocation.amount) AS total
    FROM edu.payment_allocation allocation JOIN edu.payable payable ON payable.id = allocation.payable_id
    WHERE allocation.payment_id = mapping.payment_id
) allocations ON true;

CREATE TEMP VIEW existing_batch AS
SELECT batch.id, batch.source_sha256 = settings.source_sha256
    AND batch.mapping_sha256 = settings.mapping_sha256
    AND (settings.approved_ledger_sha256 IS NULL OR batch.ledger_sha256 = settings.approved_ledger_sha256)
    AND batch.approved_by = settings.approver
    AND batch.payment_count = settings.expected_count
    AND batch.payment_total = settings.expected_total AS matches
FROM import_settings settings
JOIN edu.book_payment_import_batch batch ON batch.id = settings.batch_id;

CREATE TEMP TABLE review_issue (
    source_locator text,
    code text NOT NULL
) ON COMMIT DROP;

INSERT INTO review_issue
SELECT NULL, 'BATCH_ID_CONFLICT' FROM existing_batch WHERE NOT matches
UNION ALL
SELECT NULL, 'APPROVER_INELIGIBLE' FROM import_settings settings
WHERE NOT EXISTS (SELECT 1 FROM edu.employee_user actor
    JOIN edu.user_role membership ON membership.user_id = actor.id
    WHERE actor.id = settings.approver AND actor.active AND membership.role_code = 'SUPER_ADMIN');

SELECT EXISTS (SELECT 1 FROM existing_batch WHERE matches) AS replayed \gset
\if :replayed
\else
INSERT INTO review_issue
SELECT source_locator, 'SOURCE_AMOUNT_REQUIRED'
FROM approved_mapping WHERE source_amount IS NULL;

INSERT INTO review_issue
SELECT NULL, 'SOURCE_TOTAL_MISMATCH'
FROM import_settings
WHERE (SELECT SUM(source_amount) FROM approved_mapping) <> expected_total;

\if :apply
INSERT INTO review_issue
SELECT NULL, 'APPROVED_LEDGER_CHANGED' FROM ledger_snapshot snapshot CROSS JOIN import_settings settings
WHERE snapshot.fingerprint IS DISTINCT FROM settings.approved_ledger_sha256;
\endif

INSERT INTO review_issue
SELECT NULL, 'EXPECTED_TOTAL_MISMATCH'
FROM import_settings settings
CROSS JOIN (
    SELECT COUNT(*) AS payment_count, SUM(payment.amount) AS payment_total
    FROM approved_mapping mapping LEFT JOIN edu.payment payment ON payment.id = mapping.payment_id
) totals
WHERE totals.payment_count <> settings.expected_count
    OR totals.payment_total IS DISTINCT FROM settings.expected_total;

WITH allocation_summary AS (
    SELECT allocation.payment_id, SUM(allocation.amount) AS allocated_amount,
        BOOL_AND(orders.id IS NOT NULL AND orders.organization_id = mapping.organization_id
            AND orders.status = 'CONFIRMED') AS eligible_orders
    FROM approved_mapping mapping
    JOIN edu.payment_allocation allocation ON allocation.payment_id = mapping.payment_id
    JOIN edu.payable payable ON payable.id = allocation.payable_id
    LEFT JOIN edu.book_order orders ON orders.id = payable.book_order_id
    GROUP BY allocation.payment_id
)
INSERT INTO review_issue
SELECT mapping.source_locator, issue.code
FROM approved_mapping mapping
CROSS JOIN import_settings settings
LEFT JOIN edu.payment payment ON payment.id = mapping.payment_id
LEFT JOIN allocation_summary allocation ON allocation.payment_id = mapping.payment_id
CROSS JOIN LATERAL (VALUES
    ('PAYMENT_NOT_FOUND', payment.id IS NULL),
    ('SOURCE_AMOUNT_MISMATCH', payment.id IS NOT NULL AND mapping.source_amount <> payment.amount),
    ('PAYMENT_NOT_ACTIVE', payment.id IS NOT NULL AND (
        payment.status <> 'CONFIRMED' OR payment.reversed_payment_id IS NOT NULL
        OR EXISTS (SELECT 1 FROM edu.payment reversal WHERE reversal.reversed_payment_id = payment.id))),
    ('ALLOCATION_MISSING', allocation.payment_id IS NULL),
    ('ORDER_OR_ORGANIZATION_INELIGIBLE', allocation.eligible_orders IS FALSE),
    ('PAYMENT_LIMIT_EXCEEDED', allocation.allocated_amount > payment.amount),
    ('PAYMENT_ALREADY_LINKED', EXISTS (SELECT 1 FROM edu.book_payment existing WHERE existing.payment_id = mapping.payment_id)),
    ('SOURCE_ROW_ALREADY_LINKED', EXISTS (SELECT 1 FROM edu.book_payment_import_item imported
        WHERE imported.source_sha256 = settings.source_sha256 AND imported.source_locator = mapping.source_locator))
) issue(code, rejected)
WHERE issue.rejected;

WITH affected AS (
    SELECT DISTINCT mapping.source_locator, payable.id, payable.book_order_id, payable.amount
    FROM approved_mapping mapping
    JOIN edu.payment_allocation allocation ON allocation.payment_id = mapping.payment_id
    JOIN edu.payable payable ON payable.id = allocation.payable_id
    WHERE payable.book_order_id IS NOT NULL
), balances AS (
    SELECT affected.id, COALESCE(SUM(allocation.amount), 0) AS allocated
    FROM (SELECT DISTINCT id FROM affected) affected
    JOIN edu.payment_allocation allocation ON allocation.payable_id = affected.id
    JOIN edu.payment payment ON payment.id = allocation.payment_id
    WHERE payment.status = 'CONFIRMED' AND payment.reversed_payment_id IS NULL
        AND NOT EXISTS (SELECT 1 FROM edu.payment reversal
            WHERE reversal.reversed_payment_id = payment.id AND reversal.status = 'CONFIRMED')
    GROUP BY affected.id
), net_costs AS (
    SELECT orders.id, orders.shipping_fee
        + COALESCE(SUM(item.amount - COALESCE(returns.refunds, 0) + COALESCE(returns.fees, 0)), 0) AS net_cost
    FROM (SELECT DISTINCT book_order_id FROM affected) selected
    JOIN edu.book_order orders ON orders.id = selected.book_order_id
    LEFT JOIN edu.book_order_item item ON item.order_id = orders.id AND to_jsonb(item)->>'removed_at' IS NULL
    LEFT JOIN LATERAL (
        SELECT SUM(refund_amount) AS refunds, SUM(return_fee) AS fees
        FROM edu.return_item WHERE item_id = item.id AND status = 'CONFIRMED'
    ) returns ON true
    GROUP BY orders.id
)
INSERT INTO review_issue
SELECT DISTINCT affected.source_locator, 'ORDER_LIMIT_EXCEEDED'
FROM affected
JOIN balances ON balances.id = affected.id
JOIN net_costs ON net_costs.id = affected.book_order_id
WHERE balances.allocated > LEAST(affected.amount, net_costs.net_cost);
\endif

SELECT settings.mapping_sha256, COUNT(mapping.payment_id) AS mapped_payments, SUM(payment.amount) AS mapped_payment_total,
    (SELECT fingerprint FROM ledger_snapshot) AS ledger_sha256,
    (SELECT allocated_total FROM ledger_snapshot) AS mapped_allocated_total,
    (SELECT COUNT(*) FROM review_issue) AS issue_count, :'replayed'::boolean AS already_applied,
    SUM(mapping.source_amount) AS source_total
FROM import_settings settings
LEFT JOIN approved_mapping mapping ON true
LEFT JOIN edu.payment payment ON payment.id = mapping.payment_id
GROUP BY settings.mapping_sha256;

SELECT source_locator, code FROM review_issue ORDER BY source_locator NULLS FIRST, code;

\if :apply
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM review_issue) THEN
        RAISE EXCEPTION 'Import rejected. No ledger links were written.';
    END IF;
END
$$;
\if :replayed
\else
INSERT INTO edu.book_payment (payment_id, organization_id)
SELECT payment_id, organization_id FROM approved_mapping;

INSERT INTO edu.book_payment_import_batch
    (id, source_sha256, mapping_sha256, ledger_sha256, approved_by, payment_count, payment_total)
SELECT batch_id, source_sha256, mapping_sha256, approved_ledger_sha256, approver, expected_count, expected_total
FROM import_settings;

INSERT INTO edu.book_payment_import_item (batch_id, source_sha256, source_locator, payment_id, organization_id)
SELECT settings.batch_id, settings.source_sha256, mapping.source_locator, mapping.payment_id, mapping.organization_id
FROM import_settings settings CROSS JOIN approved_mapping mapping;

DO $$
BEGIN
    IF (SELECT fingerprint FROM ledger_snapshot) IS DISTINCT FROM
       (SELECT approved_ledger_sha256 FROM import_settings)
       OR (SELECT COUNT(*) FROM edu.book_payment_import_item item
           JOIN import_settings s ON s.batch_id = item.batch_id AND s.source_sha256 = item.source_sha256
           JOIN approved_mapping m USING (payment_id, organization_id, source_locator)
           JOIN edu.book_payment link USING (payment_id, organization_id)
           JOIN edu.payment p ON p.id = m.payment_id AND p.amount = m.source_amount)
          <> (SELECT expected_count FROM import_settings) THEN
        RAISE EXCEPTION 'Post-import reconciliation failed. All links rolled back.';
    END IF;
END
$$;
\endif
COMMIT;
\else
ROLLBACK;
\endif
