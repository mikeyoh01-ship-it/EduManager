ALTER TABLE edu.task
    ADD COLUMN renewal_end_date date,
    ADD COLUMN renewal_lead_days smallint,
    ADD CONSTRAINT task_platform_renewal_notice_ck CHECK (
        (task_type = 'PLATFORM_RENEWAL_NOTICE'
            AND platform_contract_id IS NOT NULL
            AND renewal_end_date IS NOT NULL AND renewal_lead_days IS NOT NULL
            AND renewal_lead_days IN (60, 30, 7)
            AND due_date IS NOT NULL AND due_date = renewal_end_date - renewal_lead_days)
        OR (task_type <> 'PLATFORM_RENEWAL_NOTICE' AND renewal_end_date IS NULL AND renewal_lead_days IS NULL)
    );

CREATE UNIQUE INDEX task_platform_renewal_notice_uq
    ON edu.task (platform_contract_id, renewal_end_date, renewal_lead_days)
    WHERE task_type = 'PLATFORM_RENEWAL_NOTICE';

CREATE INDEX platform_contract_renewal_end_idx
    ON edu.platform_contract (end_date)
    WHERE end_date IS NOT NULL;

GRANT SELECT (platform_contract_id, task_type, due_date, status, renewal_end_date, renewal_lead_days) ON edu.task TO edu_app;
GRANT INSERT (platform_contract_id, task_type, due_date, owner_id, status, dedup_key, renewal_end_date, renewal_lead_days)
    ON edu.task TO edu_app;
