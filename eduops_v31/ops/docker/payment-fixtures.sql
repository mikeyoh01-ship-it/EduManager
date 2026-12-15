-- Only for the disposable database. A dual-role requester must still not self-approve.
INSERT INTO edu.user_role(user_id, role_code)
SELECT id, 'APPROVER' FROM edu.employee_user WHERE login_id='staffqa';
INSERT INTO edu.role_permission(role_code, resource, action) VALUES ('FINANCE','PAYEE_SECURE','LINK');
INSERT INTO edu.payee_secure(id,payee_id,revision_no,account_cipher,holder_cipher)
VALUES ('20000000-0000-4000-8000-000000000001','10000000-0000-4000-8000-000000000009',1,
        'vault:v1:synthetic-account','vault:v1:synthetic-holder');
INSERT INTO edu.payee_secure_access(payee_id,user_id,action,granted_by)
SELECT '10000000-0000-4000-8000-000000000009',f.id,'LINK',a.id
FROM edu.employee_user f CROSS JOIN edu.employee_user a
WHERE f.login_id='financeqa' AND a.login_id='reviewqa';
