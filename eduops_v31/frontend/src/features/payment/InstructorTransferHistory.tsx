import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Checkbox, Form, Input, Modal, Space, Spin } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import type { EditablePayment } from './InstructorPaymentWorkflowModal';
import { formatAmount } from './paymentAmounts';

const reasons = { ENTRY_ERROR: '입력 오류', DUPLICATE: '중복 기록', RETURNED: '이체 반환' };
interface Entry {
  paymentId: string;
  amount: string;
  paidDate: string;
  transferRef: string;
  reversedDate: string | null;
  reason: keyof typeof reasons | null;
  replacementRef: string | null;
}

export function InstructorTransferHistory({ payment, canReverse, canConfirm, onClose, onRefresh }: {
  payment: EditablePayment;
  canReverse: boolean;
  canConfirm: boolean;
  onClose: () => void;
  onRefresh: () => void;
}) {
  const endpoint = `/api/instructor-payments/${payment.id}`;
  const [rows, setRows] = useState<Entry[]>();
  const [retry, setRetry] = useState(0);
  const [error, setError] = useState('');
  const [selection, setSelection] = useState<{ entry: Entry; correct: boolean }>();
  const [reason, setReason] = useState('');
  const [amount, setAmount] = useState('');
  const [paidDate, setPaidDate] = useState('');
  const [ref, setRef] = useState('');
  const [checked, setChecked] = useState(false);
  const [saving, setSaving] = useState(false);
  const [stale, setStale] = useState(false);
  const inFlight = useRef(false);
  const key = useRef<string | undefined>(undefined);
  useEffect(() => {
    const abort = new AbortController();
    setError('');
    apiRequest<Entry[]>(endpoint + '/transfers', { signal: abort.signal, cache: 'no-store' })
      .then(data => { if (!abort.signal.aborted) setRows(data); })
      .catch(cause => {
        if (!abort.signal.aborted) setError(cause instanceof ApiClientError ? cause.message : '이체 이력을 불러오지 못했습니다.');
      });
    return () => abort.abort();
  }, [endpoint, retry]);

  const original = selection?.entry;
  const correcting = selection?.correct;
  const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date());
  const replacementValid = !correcting || (canConfirm && /^[1-9]\d{0,17}$/.test(amount) &&
    paidDate && paidDate <= today && /^[A-Za-z0-9][A-Za-z0-9._:/-]{0,99}$/.test(ref) &&
    !rows?.some(row => row.transferRef === ref));
  const total = original && payment.actualPaid != null && replacementValid
    ? BigInt(payment.actualPaid) - BigInt(original.amount) + (correcting ? BigInt(amount) : 0n) : null;
  const validTotal = total != null && total >= 0n && payment.netExpected != null && total <= BigInt(payment.netExpected);
  const enabled = canReverse && !stale && validTotal && checked && !!reason;

  async function save() {
    if (inFlight.current || !enabled || !original) return;
    inFlight.current = true;
    setSaving(true);
    setError('');
    try {
      key.current ??= crypto.randomUUID();
      await apiRequest(endpoint + '/reverse-transfer', {
        method: 'POST', headers: { 'Idempotency-Key': key.current },
        body: JSON.stringify({ version: payment.version, paymentId: original.paymentId, reason, evidenceChecked: checked,
          replacement: correcting ? { amount, paidDate, transferRef: ref } : undefined }),
      });
      onRefresh();
    } catch (cause) {
      setError(cause instanceof ApiClientError ? cause.message : '처리 결과를 확인하지 못했습니다. 같은 내용으로 다시 시도하세요.');
      if (cause instanceof ApiClientError && (cause.status === 404 || cause.code === 'INSTRUCTOR_PAYMENT_STALE'
        || cause.code === 'IDEMPOTENCY_KEY_REUSED')) setStale(true);
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  function select(entry: Entry, correct: boolean) {
    setSelection({ entry, correct });
    setAmount('');
    setPaidDate('');
    setRef('');
    setReason('');
    setChecked(false);
    setError('');
    key.current = undefined;
  }

  return <Modal open title="이체 이력" footer={null} onCancel={() => { if (!inFlight.current) onClose(); }}>
    <p>{payment.payeeName} · {payment.purpose}</p>
    {error && <Alert type="error" showIcon message={error} action={!rows
      ? <Button onClick={() => setRetry(value => value + 1)}>다시 시도</Button>
      : stale && <Button onClick={onRefresh}>목록 새로고침</Button>} />}
    {!rows && !error && <Spin />}
    {rows?.length === 0 && <p>등록된 이체 이력이 없습니다.</p>}
    {!original && rows?.map(entry => <section key={entry.paymentId}>
      <hr />
      <p><strong>{entry.paidDate} · {formatAmount(entry.amount)}원</strong> · {entry.transferRef}</p>
      {entry.reversedDate
        ? <p>{entry.reversedDate} {entry.replacementRef ? `정정 → ${entry.replacementRef}` : '취소'} · {entry.reason && reasons[entry.reason]}</p>
        : canReverse && <Space>
          <Button danger onClick={() => select(entry, false)}>이체 기록 취소</Button>
          {canConfirm && <Button onClick={() => select(entry, true)}>이체 정정</Button>}
        </Space>}
    </section>)}
    {original && <Form layout="vertical" component={false} disabled={saving || stale}>
      <p>원본 · {original.paidDate} · {formatAmount(original.amount)}원 · {original.transferRef}</p>
      <Alert type="warning" message="기록만 변경됩니다. 은행 송금이나 환불은 실행되지 않습니다." />
      <Form.Item label="처리 사유" htmlFor="transfer-reason">
        <select id="transfer-reason" disabled={saving || stale} value={reason}
          onChange={event => { setReason(event.target.value); setChecked(false); }}>
          <option value="">사유 선택</option>
          {Object.entries(reasons).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
        </select>
      </Form.Item>
      {correcting && <>
        <Form.Item label="정정 이체액 (원)" htmlFor="replacement-amount">
          <Input id="replacement-amount" inputMode="numeric" value={amount}
            onChange={event => { setAmount(event.target.value); setChecked(false); }} />
        </Form.Item>
        <Form.Item label="정정 이체일" htmlFor="replacement-date">
          <Input id="replacement-date" type="date" max={today} value={paidDate}
            onChange={event => { setPaidDate(event.target.value); setChecked(false); }} />
        </Form.Item>
        <Form.Item label="새 이체 참조번호" htmlFor="replacement-ref" extra="기존에 등록되지 않은 번호를 입력하세요.">
          <Input id="replacement-ref" value={ref} maxLength={100}
            onChange={event => { setRef(event.target.value); setChecked(false); }} />
        </Form.Item>
      </>}
      {total != null && <p aria-live="polite">{validTotal ? `처리 후 지급액 ${formatAmount(total.toString())}원` :
        '처리 후 지급액이 허용 범위를 벗어납니다.'}</p>}
      <Checkbox checked={checked} onChange={event => setChecked(event.target.checked)}>취소·정정 증빙을 확인했습니다.</Checkbox>
      <p />
      <Space>
        <Button disabled={saving || stale} onClick={() => { setSelection(undefined); setError(''); }}>이력으로</Button>
        <Button type="primary" danger loading={saving} disabled={!enabled} onClick={() => void save()}>
          {correcting ? '정정 기록 저장' : '취소 기록 저장'}
        </Button>
      </Space>
    </Form>}
  </Modal>;
}
