import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Checkbox, Descriptions, Form, Input, Modal, Spin } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { formatAmount } from './paymentAmounts';
import type { EditablePayment } from './InstructorPaymentWorkflowModal';

const labels = {
  PENDING: '신고 대기', FILED: '신고 완료', PAID: '납부 완료', REVIEW_REQUIRED: '재검토 필요',
  UNAVAILABLE: '지급이 완료되고 원천징수액이 있는 건만 기록할 수 있습니다.',
};
interface Remittance {
  version: number;
  status: keyof typeof labels;
  incomeTax: string | null;
  localTax: string | null;
  taxMonth: string | null;
  filedDate: string | null;
  paidDate: string | null;
}

export function InstructorTaxRemittance({ payment, canRecord, onClose, onRefresh }: {
  payment: EditablePayment & { paidDate: string | null };
  canRecord: boolean;
  onClose: () => void;
  onRefresh: () => void;
}) {
  const path = `/api/instructor-payments/${payment.id}/tax-remittance`;
  const [data, setData] = useState<Remittance>();
  const [month, setMonth] = useState('');
  const [date, setDate] = useState('');
  const [checked, setChecked] = useState(false);
  const [reload, setReload] = useState(0);
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  const inFlight = useRef(false);
  const lastRequest = useRef<{ body: string; key: string } | undefined>(undefined);
  useEffect(() => {
    const abort = new AbortController();
    setError('');
    apiRequest<Remittance>(path, { signal: abort.signal, cache: 'no-store' })
      .then(value => {
        if (abort.signal.aborted) return;
        setData(value);
        setMonth(value.taxMonth ?? '');
      })
      .catch(cause => {
        if (!abort.signal.aborted) setError(cause instanceof ApiClientError ? cause.message : '신고·납부 내역을 불러오지 못했습니다.');
      });
    return () => abort.abort();
  }, [path, reload]);

  const filing = data?.status === 'PENDING';
  const stale = data && data.version !== payment.version;
  const editable = canRecord && !stale && (filing || data?.status === 'FILED');
  const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date());
  const earliest = data?.filedDate ?? payment.paidDate ?? '';
  const enabled = editable && checked && /^\d{4}-(0[1-9]|1[0-2])$/.test(month) && !!date && date >= earliest && date <= today;
  function refresh() {
    setData(undefined);
    setDate('');
    setChecked(false);
    lastRequest.current = undefined;
    setReload(value => value + 1);
  }
  async function record() {
    if (inFlight.current || !enabled) return;
    inFlight.current = true;
    setSaving(true);
    setError('');
    try {
      const body = JSON.stringify({ version: payment.version, step: filing ? 'FILE' : 'PAY',
        taxMonth: month, date, evidenceChecked: checked });
      if (lastRequest.current?.body !== body) {
        lastRequest.current = { body, key: crypto.randomUUID() };
      }
      await apiRequest(path, { method: 'POST', headers: { 'Idempotency-Key': lastRequest.current.key }, body });
      refresh();
    } catch (cause) {
      setError(cause instanceof ApiClientError ? cause.message : '처리 결과를 확인하지 못했습니다. 내역을 다시 조회하세요.');
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }
  return <Modal open title="원천징수 신고·납부" footer={null} onCancel={() => { if (!inFlight.current) onClose(); }}>
    <p>{payment.payeeName} · {payment.purpose}</p>
    {error && <Alert type="error" message={error} action={<Button onClick={refresh}>다시 조회</Button>} />}
    {!data && !error && <Spin />}
    {stale && <Alert type="warning" message="지급 내역이 변경됐습니다." action={<Button onClick={onRefresh}>목록 새로고침</Button>} />}
    {data && !stale && <>
      <Descriptions bordered size="small" column={1}>
        <Descriptions.Item label="상태">{labels[data.status]}</Descriptions.Item>
        <Descriptions.Item label="소득세 (원)">{formatAmount(data.incomeTax)}</Descriptions.Item>
        <Descriptions.Item label="지방소득세 (원)">{formatAmount(data.localTax)}</Descriptions.Item>
        {data.taxMonth && <Descriptions.Item label="귀속월">{data.taxMonth}</Descriptions.Item>}
        {data.filedDate && <Descriptions.Item label="신고일">{data.filedDate}</Descriptions.Item>}
        {data.paidDate && <Descriptions.Item label="납부일">{data.paidDate}</Descriptions.Item>}
      </Descriptions>
      {data.status === 'REVIEW_REQUIRED' && <Alert type="warning" message="기존 신고 내역과 현재 지급 건을 대조해 주세요. 추가 기록은 보류됩니다." />}
      {editable && <Form layout="vertical" component={false} disabled={saving}>
        <p>이미 처리한 신고·납부 내역을 기록합니다. 세무기관에 전송되거나 출금되지 않습니다.</p>
        {filing && <Form.Item label="귀속월" htmlFor="tax-month">
          <Input id="tax-month" type="month" value={month} onChange={event => { setMonth(event.target.value); setChecked(false); }} />
        </Form.Item>}
        <Form.Item label={filing ? '신고일' : '납부일'} htmlFor="tax-event-date">
          <Input id="tax-event-date" type="date" min={earliest} max={today} value={date}
            onChange={event => { setDate(event.target.value); setChecked(false); }} />
        </Form.Item>
        <Checkbox checked={checked} onChange={event => setChecked(event.target.checked)}>
          {filing ? '신고' : '납부'} 증빙과 세액을 확인했습니다.
        </Checkbox>
        <div style={{ marginTop: 16 }}><Button type="primary" loading={saving} disabled={!enabled} onClick={() => void record()}>
          {filing ? '신고 기록 저장' : '납부 기록 저장'}
        </Button></div>
      </Form>}
    </>}
  </Modal>;
}
