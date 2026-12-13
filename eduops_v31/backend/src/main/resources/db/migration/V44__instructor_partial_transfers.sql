-- One obligation per instructor payment, with one allocation per bank transfer.
CREATE UNIQUE INDEX payable_instructor_payment_unique_idx
    ON edu.payable (instructor_payment_id) WHERE instructor_payment_id IS NOT NULL;
DROP INDEX edu.payable_instructor_payment_idx;

-- Preserve the original response for retries even after the balance is settled.
ALTER TABLE edu.instructor_transfer_confirmation
    ADD COLUMN partial boolean NOT NULL DEFAULT false;
