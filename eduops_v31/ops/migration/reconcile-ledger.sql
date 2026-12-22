-- Compare frozen PostgreSQL copies with preserved IDs. Output no raw keys or amounts.
WITH ledger(source, identity_key, facts) AS (
    SELECT 'payment_batch', id::text, jsonb_build_array(business_year,season_code,batch_no,status)
    FROM edu.payment_batch
    UNION ALL
    SELECT 'instructor_payment', id::text,
           jsonb_build_array(business_year,season_code,batch_id,organization_id,run_id,payee_id,
               status,reverse_of,tax_mode,tax_rule_version,base_fee,material_fee,other_amount,
               reimbursed_amount,withholding_base,supply_amount,source_net,source_tax,
               gross_amount,net_expected,actual_paid,income_tax,local_tax,vat_amount)
    FROM edu.instructor_payment
    UNION ALL
    SELECT 'tax_remittance', id::text,
           jsonb_build_array(instructor_payment_id,to_char(tax_month,'YYYY-MM-DD'),status,income_tax,local_tax)
    FROM edu.tax_remittance
    UNION ALL
    SELECT 'payment', id::text, jsonb_build_array(status,reversed_payment_id,amount)
    FROM edu.payment
    UNION ALL
    SELECT 'payable', id::text, jsonb_build_array(book_order_id,instructor_payment_id,amount)
    FROM edu.payable
    UNION ALL
    SELECT 'payment_allocation', payment_id::text || ':' || payable_id::text, jsonb_build_array(amount)
    FROM edu.payment_allocation
    UNION ALL
    SELECT 'instructor_transfer_confirmation', payment_id::text, jsonb_build_array(instructor_payment_id)
    FROM edu.instructor_transfer_confirmation
    UNION ALL
    SELECT 'instructor_transfer_reversal', original_id::text, jsonb_build_array(reversal_id,replacement_id)
    FROM edu.instructor_transfer_reversal
    UNION ALL
    SELECT 'book_payment_reversal', original_payment_id::text,
           jsonb_build_array(reversal_payment_id,replacement_payment_id)
    FROM edu.book_payment_reversal
)
SELECT source COLLATE "C",
       encode(sha256(convert_to(jsonb_build_array(source,identity_key)::text,'UTF8')),'hex') COLLATE "C",
       encode(sha256(convert_to(jsonb_build_array(source,identity_key,facts)::text,'UTF8')),'hex')
FROM ledger
ORDER BY 1,2;
