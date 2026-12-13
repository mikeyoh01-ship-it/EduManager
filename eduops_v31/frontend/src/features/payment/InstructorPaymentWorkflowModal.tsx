import { useRef, useState } from 'react';
import { Alert, Checkbox, Descriptions, Form, Input, InputNumber, Modal } from 'antd';
import { amountsDiffer, comparedAmount, formatAmount, transferBalance } from './paymentAmounts';
import { ApiClientError, apiRequest } from '../../api/client';

export interface EditablePayment {
  id: string;
  version: number;
  purpose: string;
  payeeName: string;
  paymentKind: string | null;
  note: string | null;
  baseFee: string | null;
  materialFee: string | null;
  otherAmount: string | null;
  reimbursedAmount: string | null;
  netExpected: string | null;
  sourceNet: string | null;
  actualPaid: string | null;
}

interface Fields {
  purpose: string;
  paymentKind?: string;
  note?: string;
  amounts?: Record<string, string | null>;
}

export type PaymentAction = 'edit' | 'submit' | 'review' | 'approve' | 'confirm-transfer';
const titles: Record<PaymentAction, string> = {
  edit: '지급 초안 수정', submit: '지급요청 제출', review: '지급 검토 완료', approve: '지급 승인',
  'confirm-transfer': '이체 확인',
};
const amountFields = [
  ['baseFee', '기본금액 (원)'], ['materialFee', '교안비 (원)'],
  ['otherAmount', '기타비용 (원)'], ['reimbursedAmount', '실비 (원)'],
] as const;

export function approvalIssue(payment: EditablePayment, canReadFinance: boolean) {
  if (!canReadFinance) return '지급 승인에는 재무 조회 권한이 필요합니다.';
  const { netExpected, sourceNet, actualPaid } = payment;
  if (netExpected == null || BigInt(netExpected) <= 0n) return '세무 검토에서 실지급 예정액을 먼저 확정해 주세요.';
  if (amountsDiffer(sourceNet, netExpected) || amountsDiffer(actualPaid, netExpected)) {
    return '실지급 예정액과 다른 금액이 있어 승인할 수 없습니다. 원본 자료와 이체 증빙을 확인해 주세요.';
  }
}

export function InstructorPaymentWorkflowModal({ payment, action, canReadFinance, onClose, onSaved, onStale }: {
  payment: EditablePayment;
  action: PaymentAction;
  canReadFinance: boolean;
  onClose: () => void;
  onSaved: () => void;
  onStale: () => void;
}) {
  const [form] = Form.useForm<Fields>();
  const [saving, setSaving] = useState(false);
  const [stale, setStale] = useState(false);
  const [error, setError] = useState('');
  const inFlight = useRef(false);
  const key = useRef<string | undefined>(undefined);
  const confirming = action === 'confirm-transfer';
  const [amount, setAmount] = useState('');
  const [paidDate, setPaidDate] = useState('');
  const [transferRef, setTransferRef] = useState('');
  const [evidenceChecked, setEvidenceChecked] = useState(false);
  const [partial, setPartial] = useState(false);
  const remaining = confirming ? transferBalance(payment.netExpected, payment.actualPaid) : null;
  const entered = /^[1-9]\d{0,17}$/.test(amount) ? BigInt(amount) : null;
  const matches = remaining != null && entered != null && (partial ? entered < remaining : entered === remaining);
  const validRef = /^[A-Za-z0-9][A-Za-z0-9._:/-]{0,99}$/.test(transferRef);
  const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date());
  const invalidTransfer = confirming && (!canReadFinance || !matches || !paidDate || paidDate > today ||
    !validRef || !evidenceChecked || amountsDiffer(payment.sourceNet, payment.netExpected));
  const confirmLabel = partial ? '부분 지급 기록' : '지급 완료 기록';
  const issue = action === 'approve' ? approvalIssue(payment, canReadFinance) : undefined;
  const endpoint = `/api/instructor-payments/${payment.id}`;

  async function save(values?: Fields) {
    if (inFlight.current || stale || issue || invalidTransfer) return;
    inFlight.current = true;
    setSaving(true);
    setError('');
    try {
      if (action === 'edit' && values) {
        const { amounts, ...fields } = values;
        await apiRequest(endpoint, {
          method: 'PATCH',
          body: JSON.stringify({ version: payment.version, ...fields, ...(canReadFinance && amounts ? { amounts } : {}) }),
        });
      } else if (action !== 'edit') {
        key.current ??= crypto.randomUUID();
        await apiRequest(`${endpoint}/${action}`, {
          method: 'POST', headers: { 'Idempotency-Key': key.current },
          body: JSON.stringify({ version: payment.version,
            ...(confirming ? { amount, paidDate, transferRef, evidenceChecked, partial: partial || undefined } : {}) }),
        });
      }
      onSaved();
    } catch (cause) {
      setError(cause instanceof ApiClientError ? cause.message : '지급 상태를 변경하지 못했습니다.');
      if (cause instanceof ApiClientError && (cause.status === 404 || cause.code === 'INSTRUCTOR_PAYMENT_STALE'
        || cause.code === 'INSTRUCTOR_PAYMENT_SOURCE_NET_MISMATCH' || cause.code === 'INSTRUCTOR_PAYMENT_ACTUAL_PAID_MISMATCH')) {
        setStale(true);
        onStale();
      }
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  return (
    <Modal open title={titles[action]} okText={confirming ? confirmLabel : action === 'edit' ? '저장' : titles[action]} cancelText="닫기"
      confirmLoading={saving} okButtonProps={{ disabled: stale || Boolean(issue) || invalidTransfer }}
      onOk={() => { if (action === 'edit') form.submit(); else void save(); }}
      onCancel={() => { if (!inFlight.current) onClose(); }}>
      {error && <Alert type="error" showIcon message={error}
        description={stale ? '창을 닫고 새로 조회된 목록에서 지급 건을 다시 확인해 주세요.' : undefined} />}
      {action === 'edit' ? <Form form={form} layout="vertical" disabled={saving || stale} onFinish={save}
        initialValues={{
          purpose: payment.purpose, paymentKind: payment.paymentKind ?? '', note: payment.note ?? '',
          amounts: Object.fromEntries(amountFields.map(([field]) => [field, payment[field]])),
        }}>
        <Form.Item name="purpose" label="지급사유" rules={[{ required: true, whitespace: true }]}><Input maxLength={300} /></Form.Item>
        <Form.Item name="paymentKind" label="지급구분"><Input maxLength={100} /></Form.Item>
        {canReadFinance && amountFields.map(([field, label]) => (
          <Form.Item key={field} name={['amounts', field]} label={label}
            rules={[{ pattern: /^\d{1,18}$/, message: '0 이상의 원 단위 금액을 입력하세요.' }]}>
            <InputNumber stringMode min="0" max="999999999999999999" precision={0} />
          </Form.Item>
        ))}
        <Form.Item name="note" label="비고"><Input.TextArea maxLength={2000} /></Form.Item>
      </Form> : <p>{payment.payeeName} · {payment.purpose}</p>}
      {(action === 'approve' || confirming) && canReadFinance && !stale && <Descriptions column={1} size="small" bordered>
        <Descriptions.Item label="실지급 예정액 (원)">{formatAmount(payment.netExpected)}</Descriptions.Item>
        <Descriptions.Item label="원본 실지급액 (원)">{comparedAmount(payment.sourceNet, payment.netExpected)}</Descriptions.Item>
        <Descriptions.Item label="실제 지급액 (원)">{confirming ? formatAmount(payment.actualPaid) :
          comparedAmount(payment.actualPaid, payment.netExpected)}</Descriptions.Item>
        {confirming && <Descriptions.Item label="지급 잔액 (원)">{formatAmount(remaining?.toString())}</Descriptions.Item>}
      </Descriptions>}
      {confirming && canReadFinance && !stale && <Form layout="vertical" disabled={saving} component={false}>
        <p>은행에서 이체한 내역을 기록합니다. 이 화면에서는 송금되지 않습니다.</p>
        {amountsDiffer(payment.sourceNet, payment.netExpected) &&
          <Alert type="warning" message="원본 실지급액과 예정액이 달라 지급을 완료할 수 없습니다." />}
        <Checkbox checked={partial} disabled={saving || remaining == null || remaining <= 1n}
          onChange={event => { setPartial(event.target.checked); setEvidenceChecked(false); }}>부분 지급</Checkbox>
        <Form.Item label="실제 이체액 (원)" htmlFor="transfer-amount"
          extra={<span aria-live="polite">{matches ? `이체 후 잔액 ${formatAmount((remaining - entered).toString())}원` :
            partial ? '잔액보다 작은 금액을 원 단위로 입력하세요.' : '지급 잔액 전액을 입력하세요.'}</span>}>
          <Input id="transfer-amount" inputMode="numeric" value={amount}
            onChange={event => { setAmount(event.target.value); setEvidenceChecked(false); }} />
        </Form.Item>
        <Form.Item label="이체일" htmlFor="transfer-date" help="승인일과 직전 이체일보다 이르지 않은 날짜를 오늘까지 선택하세요.">
          <Input id="transfer-date" type="date" max={today} value={paidDate}
            onChange={event => { setPaidDate(event.target.value); setEvidenceChecked(false); }} />
        </Form.Item>
        <Form.Item label="이체 참조번호" htmlFor="transfer-ref"
          help={transferRef && !validRef ? '영문 또는 숫자로 시작하고 영문, 숫자, . _ : / - 만 사용하세요.' : undefined}>
          <Input id="transfer-ref" value={transferRef} maxLength={100}
            onChange={event => { setTransferRef(event.target.value); setEvidenceChecked(false); }} />
        </Form.Item>
        <Checkbox checked={evidenceChecked} onChange={event => setEvidenceChecked(event.target.checked)}>
          이체 증빙에서 지급대상, 금액, 이체일과 참조번호를 확인했습니다.
        </Checkbox>
      </Form>}
      {issue && <Alert type="warning" showIcon message={issue} />}
    </Modal>
  );
}
