import { useRef, useState } from 'react';
import { Alert, Form, Input, InputNumber, Modal } from 'antd';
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
  const endpoint = `/api/instructor-payments/${payment.id}`;

  async function save(values?: Fields) {
    if (inFlight.current || stale) return;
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
      if (cause instanceof ApiClientError && (cause.code === 'INSTRUCTOR_PAYMENT_STALE' || cause.status === 404)) {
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
      confirmLoading={saving} okButtonProps={{ disabled: stale }}
      onOk={() => { if (action === 'edit') form.submit(); else void save(); }}
      onCancel={() => { if (!inFlight.current) onClose(); }}>
      {error && <Alert type="error" showIcon message={error} />}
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
    </Modal>
  );
}
