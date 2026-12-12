import { useRef, useState } from 'react';
import { Alert, Descriptions, Form, Input, InputNumber, Modal } from 'antd';
import { amountsDiffer, comparedAmount, formatAmount } from './paymentAmounts';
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

export type PaymentAction = 'edit' | 'submit' | 'review' | 'approve';
const titles: Record<PaymentAction, string> = {
  edit: '지급 초안 수정', submit: '지급요청 제출', review: '지급 검토 완료', approve: '지급 승인',
};
const amountFields = [
  ['baseFee', '기본금액 (원)'], ['materialFee', '교안비 (원)'],
  ['otherAmount', '기타비용 (원)'], ['reimbursedAmount', '실비 (원)'],
] as const;

function approvalIssue(payment: EditablePayment, canReadFinance: boolean) {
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
  const issue = action === 'approve' ? approvalIssue(payment, canReadFinance) : undefined;
  const endpoint = `/api/instructor-payments/${payment.id}`;

  async function save(values?: Fields) {
    if (inFlight.current || stale || issue) return;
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
          body: JSON.stringify({ version: payment.version }),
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
    <Modal open title={titles[action]} okText={action === 'edit' ? '저장' : titles[action]} cancelText="닫기"
      confirmLoading={saving} okButtonProps={{ disabled: stale || Boolean(issue) }}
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
      {action === 'approve' && canReadFinance && !stale && <Descriptions column={1} size="small" bordered>
        <Descriptions.Item label="실지급 예정액 (원)">{formatAmount(payment.netExpected)}</Descriptions.Item>
        <Descriptions.Item label="원본 실지급액 (원)">{comparedAmount(payment.sourceNet, payment.netExpected)}</Descriptions.Item>
        <Descriptions.Item label="실제 지급액 (원)">{comparedAmount(payment.actualPaid, payment.netExpected)}</Descriptions.Item>
      </Descriptions>}
      {issue && <Alert type="warning" showIcon message={issue} />}
    </Modal>
  );
}
