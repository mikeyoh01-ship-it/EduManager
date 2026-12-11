import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, InputNumber, Modal, Table } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface ReturnFields {
  quantity: number;
  refundAmount: string;
  returnFee: string;
}

interface BookReturn {
  id: string;
  itemId: string;
  title: string;
  quantity: number;
  refundAmount: string | null;
  returnFee: string | null;
  status: string;
  createdAt: string | null;
}

const statuses: Record<string, string> = { PENDING: '대기', CONFIRMED: '확정', CANCELLED: '취소' };
const formatAmount = (value?: string | null) => value == null ? '미확인' : BigInt(value).toLocaleString('ko-KR');

export function BookReturnModal({ orderId, item, canRegister, canReadFinance, onClose, onSaved }: {
  orderId: string;
  item?: { id: string; title: string; quantity: number };
  canRegister: boolean;
  canReadFinance: boolean;
  onClose: () => void;
  onSaved: () => void;
}) {
  const [form] = Form.useForm<ReturnFields>();
  const [rows, setRows] = useState<BookReturn[]>([]);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [loadError, setLoadError] = useState('');
  const [refresh, setRefresh] = useState(0);
  const [saveError, setSaveError] = useState('');
  const inFlight = useRef(false);
  const key = useRef<string | undefined>(undefined);
  const endpoint = `/api/book-orders/${orderId}/returns`;
  const remainingQuantity = item ? Math.max(0, item.quantity - rows.reduce((returned, row) =>
    row.itemId === item.id && row.status !== 'CANCELLED' ? returned + row.quantity : returned, 0)) : 0;

  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setLoadError('');
    setRows([]);
    apiRequest<BookReturn[]>(endpoint, { signal: request.signal })
      .then((data) => { if (!request.signal.aborted) setRows(data); })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) {
          setLoadError(cause instanceof ApiClientError ? cause.message : '반품 이력을 불러오지 못했습니다.');
        }
      })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [endpoint, refresh]);

  async function save(values: ReturnFields) {
    if (!item || !canRegister || inFlight.current || loading || loadError || values.quantity > remainingQuantity) return;
    inFlight.current = true;
    setSaving(true);
    setSaveError('');
    try {
      key.current ??= crypto.randomUUID();
      const entry = await apiRequest<BookReturn>(endpoint, {
        method: 'POST',
        headers: { 'Idempotency-Key': key.current },
        body: JSON.stringify({ itemId: item.id, ...values }),
      });
      setRows((current) => [entry, ...current.filter((row) => row.id !== entry.id)]);
      key.current = undefined;
      form.resetFields();
      onSaved();
    } catch (cause) {
      setSaveError(cause instanceof ApiClientError ? cause.message : '반품을 등록하지 못했습니다.');
      if (cause instanceof ApiClientError && cause.code === 'BOOK_RETURN_QUANTITY_EXCEEDED') {
        setLoading(true);
        setRefresh((value) => value + 1);
      }
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  return (
    <Modal open title="교재 반품 이력" width={800} footer={null}
      onCancel={() => { if (!inFlight.current) onClose(); }}>
      {loadError && <Alert type="error" showIcon message={loadError}
        action={<Button size="small" disabled={loading || saving} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
      <Table<BookReturn> rowKey="id" size="small" dataSource={rows} loading={loading}
        pagination={{ pageSize: 10 }} locale={{ emptyText: loadError ? '반품 이력을 확인할 수 없습니다.' : '등록된 반품 기록이 없습니다.' }}
        columns={[
          { title: '도서', dataIndex: 'title' },
          { title: '반품 부수', dataIndex: 'quantity', align: 'right' },
          ...(canReadFinance ? [
            { title: '환불액', dataIndex: 'refundAmount', align: 'right' as const, render: formatAmount },
            { title: '반품비', dataIndex: 'returnFee', align: 'right' as const, render: formatAmount },
          ] : []),
          { title: '상태', dataIndex: 'status', render: (value: string) => statuses[value] ?? value },
          { title: '등록 일시 (한국시간)', dataIndex: 'createdAt',
            render: (value: string | null) => value ? value.replace('T', ' ').slice(0, 16) : '미확인' },
        ]} />
      {canRegister && item && <>
        {saveError && <Alert type="error" showIcon message={saveError} />}
        <Form form={form} layout="vertical" onFinish={save} disabled={loading || saving || Boolean(loadError)}
          initialValues={{ returnFee: '0' }} onValuesChange={() => { key.current = undefined; }}>
          <p>반품 도서 {item.title} · 주문 {item.quantity}부</p>
          {!loading && !loadError && <p>반품 가능 {remainingQuantity}부</p>}
          <Form.Item name="quantity" label="반품 부수"
            rules={[{ required: true, type: 'integer', min: 1, max: remainingQuantity,
              message: `반품 부수를 1부부터 ${remainingQuantity}부까지 입력해 주세요.` }]}>
            <InputNumber min={1} precision={0} />
          </Form.Item>
          <Form.Item name="refundAmount" label="환불액 (원)" rules={[{ required: true }]}>
            <InputNumber stringMode min="0" max="999999999999999999" precision={0} />
          </Form.Item>
          <Form.Item name="returnFee" label="반품비 (원)" rules={[{ required: true }]}>
            <InputNumber stringMode min="0" max="999999999999999999" precision={0} />
          </Form.Item>
          <Button type="primary" htmlType="submit" loading={saving}
            disabled={loading || saving || Boolean(loadError) || remainingQuantity === 0}>반품 등록</Button>
        </Form>
      </>}
    </Modal>
  );
}
