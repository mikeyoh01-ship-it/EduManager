import { useRef, useState } from 'react';
import { Alert, Form, Input, Modal, Select } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

export interface BookOrderDraft {
  orderId: string;
  version: number;
  orderDate: string | null;
  note: string | null;
}

interface DraftValues {
  status: 'DRAFT' | 'CONFIRMED' | 'CANCELLED';
  orderDate?: string;
  note?: string;
}

export function BookOrderDraftModal({ draft, onClose, onSaved, onStale }: {
  draft: BookOrderDraft;
  onClose: () => void;
  onSaved: () => void;
  onStale: () => void;
}) {
  const [form] = Form.useForm<DraftValues>();
  const [saving, setSaving] = useState(false);
  const [stale, setStale] = useState(false);
  const [error, setError] = useState('');
  const inFlight = useRef(false);

  async function save(values: DraftValues) {
    if (inFlight.current || stale) return;
    inFlight.current = true;
    setSaving(true);
    setError('');
    try {
      await apiRequest<void>(`/api/book-orders/${draft.orderId}`, {
        method: 'PATCH',
        body: JSON.stringify({
          version: draft.version,
          status: values.status,
          orderDate: values.orderDate || null,
          note: values.note?.trim() || null,
        }),
      });
      onSaved();
    } catch (cause) {
      setError(cause instanceof ApiClientError ? cause.message : '교재 주문을 변경하지 못했습니다.');
      if (cause instanceof ApiClientError && (cause.code === 'BOOK_ORDER_STALE' || cause.status === 404)) {
        setStale(true);
        onStale();
      }
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  return (
    <Modal open title="교재 주문 수정" okText="저장" cancelText="닫기" confirmLoading={saving}
      okButtonProps={{ disabled: stale }} onOk={form.submit} onCancel={() => { if (!inFlight.current) onClose(); }}>
      {error && <Alert type="error" showIcon message={error} />}
      <Form form={form} layout="vertical" disabled={saving || stale} onFinish={save}
        initialValues={{ status: 'DRAFT', orderDate: draft.orderDate ?? '', note: draft.note ?? '' }}>
        <Form.Item name="orderDate" label="주문일" dependencies={['status']} rules={[
          ({ getFieldValue }) => ({ required: getFieldValue('status') === 'CONFIRMED', message: '확정할 주문의 주문일을 입력하세요.' }),
        ]}>
          <Input type="date" />
        </Form.Item>
        <Form.Item name="note" label="비고"><Input.TextArea maxLength={2000} /></Form.Item>
        <Form.Item name="status" label="주문 상태" rules={[{ required: true }]}>
          <Select options={[
            { value: 'DRAFT', label: '초안 유지' },
            { value: 'CONFIRMED', label: '주문 확정' },
            { value: 'CANCELLED', label: '초안 취소' },
          ]} />
        </Form.Item>
      </Form>
    </Modal>
  );
}
