-- Least-privilege access for encrypted account revisions. No RRN access is granted.
GRANT USAGE ON SCHEMA edu TO edu_app;
REVOKE ALL PRIVILEGES ON TABLE edu.payee FROM edu_app;
REVOKE ALL PRIVILEGES ON TABLE edu.payee_secure FROM edu_app;
GRANT SELECT (id, active) ON TABLE edu.payee TO edu_app;
GRANT SELECT (id, payee_id, revision_no, account_cipher, holder_cipher, bank_name)
    ON TABLE edu.payee_secure TO edu_app;
GRANT INSERT (id, payee_id, revision_no, account_cipher, holder_cipher, bank_name, created_by)
    ON TABLE edu.payee_secure TO edu_app;
GRANT INSERT ON TABLE edu.audit_event TO edu_app;
GRANT USAGE ON SEQUENCE edu.audit_event_id_seq TO edu_app;
