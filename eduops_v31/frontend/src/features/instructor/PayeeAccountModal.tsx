import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Alert, Button, Descriptions, Form, Input, Modal, Select, Spin } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface Revision { id: string; revisionNo: number }
interface Account { bankName: string; accountNumber: string; accountHolder: string }

const purposes = [
  { value: 'PAYMENT_PREPARATION', label: '지급 준비' },
  { value: 'PAYMENT_CORRECTION', label: '지급 정정' },
  { value: 'SETTLEMENT_RECONCILIATION', label: '정산 대조' },
];

export function PayeeAccountModal({ payee, mode, onClose }: {
  payee: { id: string; name: string };
  mode: 'write' | 'reveal';
  onClose: () => void;
}) {
  const write = mode === 'write';
  const path = `/api/payees/${payee.id}/secure-info`;
  const [versions, setVersions] = useState<Revision[]>();
  const [selected, setSelected] = useState<string>();
  const [reason, setReason] = useState<string>();
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [saved, setSaved] = useState<number>();
  const [account, setAccount] = useState<Account>();
  const [retryOnly, setRetryOnly] = useState(false);
  const key = useRef<string | undefined>(undefined);
  const pending = useRef<AbortController | undefined>(undefined);
  const form = useRef<HTMLFormElement>(null);

  useEffect(() => {
    const request = new AbortController();
    apiRequest<Revision[] | undefined>(path + (write ? '/registration' : '/revisions'),
      { cache: 'no-store', signal: request.signal })
      .then(rows => {
        if (request.signal.aborted) return;
        setVersions(rows ?? []);
        setSelected(rows?.[0]?.id);
      }).catch(cause => {
        if (!request.signal.aborted) setError(cause instanceof ApiClientError && cause.status === 403
          ? '이 지급대상에 대한 계좌 처리 권한이 없습니다.' : '계좌 서비스를 사용할 수 없습니다. 설정과 연결 상태를 확인해 주세요.');
      });
    return () => { request.abort(); pending.current?.abort(); };
  }, [path, write]);

  useEffect(() => {
    function close() {
      pending.current?.abort();
      form.current?.reset();
      setAccount(undefined);
      onClose();
    }
    function onVisibility() { if (document.hidden) close(); }
    document.addEventListener('visibilitychange', onVisibility);
    window.addEventListener('pagehide', close);
    const timer = account ? window.setTimeout(close, 30000) : undefined;
    return () => {
      window.clearTimeout(timer);
      document.removeEventListener('visibilitychange', onVisibility);
      window.removeEventListener('pagehide', close);
    };
  }, [account, onClose]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending.current || !reason || (!write && !selected)) return;
    const fields = new FormData(event.currentTarget);
    const request = new AbortController();
    pending.current = request;
    setBusy(true);
    setError('');
    try {
      const options = { cache: 'no-store' as const, signal: request.signal,
        body: JSON.stringify({ ...Object.fromEntries(fields), reasonCode: reason }) };
      if (write) {
        key.current ??= crypto.randomUUID();
        const result = await apiRequest<Revision>(path + '/' + key.current, { ...options, method: 'PUT' });
        if (!request.signal.aborted) setSaved(result.revisionNo);
      } else {
        form.current?.reset();
        const result = await apiRequest<Account>(path + '/' + selected + '/reveal', { ...options, method: 'POST' });
        if (!request.signal.aborted && !document.hidden) setAccount(result);
      }
    } catch (cause) {
      if (request.signal.aborted) return;
      if (write && (!(cause instanceof ApiClientError) || cause.status >= 500)) {
        setRetryOnly(true);
        setError('저장 결과를 확인하지 못했습니다. 같은 내용으로 다시 시도하세요.');
      } else {
        setError(cause instanceof ApiClientError ? cause.message : '계좌 정보를 확인할 수 없습니다.');
      }
    } finally {
      pending.current = undefined;
      if (!request.signal.aborted) setBusy(false);
    }
  }

  return <Modal open title={payee.name + (write ? ' · 계좌 등록' : ' · 계좌 열람')} footer={null}
    maskClosable={false} closable={!busy || !write} onCancel={() => { if (!busy || !write) onClose(); }}>
    {error && <Alert type="error" showIcon message={error} />}
    {!versions && !error && <Spin />}
    {saved && <Alert type="success" message={`계좌 버전 ${saved} 등록 완료`}
      description="기존 지급 건의 연결 계좌는 바뀌지 않습니다." />}
    {account && <div className="edu-no-print">
      <Alert type="warning" message="30초 후 또는 다른 탭으로 이동하면 자동으로 닫힙니다." />
      <Descriptions bordered column={1} size="small">
        <Descriptions.Item label="은행">{account.bankName}</Descriptions.Item>
        <Descriptions.Item label="계좌번호">{account.accountNumber}</Descriptions.Item>
        <Descriptions.Item label="예금주">{account.accountHolder}</Descriptions.Item>
      </Descriptions>
      <Button onClick={onClose}>즉시 닫기</Button>
    </div>}
    {versions && !write && !versions.length && <Alert type="info" message="등록된 계좌가 없습니다." />}
    {versions && (write || versions.length > 0) && !saved && !account &&
      <form className="edu-no-print" autoComplete="off" ref={form} onSubmit={submit}>
        <Form component={false} layout="vertical">
          <p>{write ? '기존 계좌를 유지하고 새 버전으로 등록합니다.' : '열람 사유와 접속 계정이 감사 이력에 기록됩니다.'}</p>
          {!write && <Form.Item label="계좌 버전" htmlFor="account-version">
            <Select id="account-version" value={selected} disabled={busy} onChange={setSelected}
              options={versions.map(v => ({ value: v.id, label: '버전 ' + v.revisionNo }))} />
          </Form.Item>}
          <Form.Item label="업무 사유" htmlFor="account-purpose">
            <Select id="account-purpose" placeholder="사유 선택" options={purposes} value={reason}
              disabled={busy || retryOnly} onChange={setReason} />
          </Form.Item>
          {write ? <>
            <Form.Item label="은행명" htmlFor="account-bank"><Input id="account-bank" name="bankName"
              required maxLength={100} readOnly={busy || retryOnly} /></Form.Item>
            <Form.Item label="계좌번호" htmlFor="account-number"><Input id="account-number" name="accountNumber"
              required inputMode="numeric" maxLength={34} pattern="[0-9]{4,34}" placeholder="숫자만 입력"
              readOnly={busy || retryOnly} /></Form.Item>
            <Form.Item label="예금주" htmlFor="account-holder"><Input id="account-holder" name="accountHolder"
              required maxLength={100} readOnly={busy || retryOnly} /></Form.Item>
          </> : <Form.Item label="현재 비밀번호" htmlFor="account-password">
            <Input id="account-password" type="password" name="currentPassword" autoComplete="off" required maxLength={1024} disabled={busy} />
          </Form.Item>}
          <Button type="primary" htmlType="submit" loading={busy} disabled={!reason}>
            {write ? (retryOnly ? '같은 내용으로 재시도' : '계좌 저장') : '재인증 후 열람'}
          </Button>
        </Form>
      </form>}
  </Modal>;
}
