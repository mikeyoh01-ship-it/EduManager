import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, Input, InputNumber, Modal, Select, Space } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface ItemFields {
  id?: string;
  bookId?: string;
  title?: string;
  quantity: number;
  unitPrice: string;
}
interface ItemEditor {
  version: number;
  items: ItemFields[];
  books: { id: string; name: string }[];
}

export function BookOrderItemsModal({ orderId, onClose, onSaved, onStale }: {
  orderId: string;
  onClose: () => void;
  onSaved: () => void;
  onStale: () => void;
}) {
  const [form] = Form.useForm<{ items: ItemFields[] }>();
  const [editor, setEditor] = useState<ItemEditor>();
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [stale, setStale] = useState(false);
  const [error, setError] = useState('');
  const [loadError, setLoadError] = useState('');
  const [refresh, setRefresh] = useState(0);
  const inFlight = useRef(false);
  const endpoint = `/api/book-orders/${orderId}/items`;

  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setLoadError('');
    setEditor(undefined);
    apiRequest<ItemEditor>(endpoint, { signal: request.signal })
      .then((data) => {
        if (request.signal.aborted) return;
        form.setFieldsValue({ items: data.items });
        setEditor(data);
      })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) setLoadError(cause instanceof ApiClientError ? cause.message : '주문 품목을 불러오지 못했습니다.');
      })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [endpoint, form, refresh]);

  async function save(values: { items: ItemFields[] }) {
    if (!editor || inFlight.current || stale) return;
    inFlight.current = true;
    setSaving(true);
    setError('');
    try {
      await apiRequest(endpoint, {
        method: 'PATCH',
        body: JSON.stringify({
          version: editor.version,
          items: values.items.map(({ id, bookId, quantity, unitPrice }) => (
            id ? { id, quantity, unitPrice } : { bookId, quantity, unitPrice }
          )),
        }),
      });
      onSaved();
    } catch (cause) {
      setError(cause instanceof ApiClientError ? cause.message : '주문 품목을 저장하지 못했습니다.');
      if (cause instanceof ApiClientError && (cause.code === 'BOOK_ORDER_STALE' || cause.status === 404)) {
        setStale(true);
        onStale();
      }
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  const options = editor?.books.map(({ id, name }) => ({ value: id, label: name })) ?? [];

  return (
    <Modal open title="교재 주문 품목 수정" width={790} okText="저장" cancelText="닫기"
      confirmLoading={saving} okButtonProps={{ disabled: loading || !editor || stale }}
      onOk={form.submit} onCancel={() => { if (!inFlight.current) onClose(); }}>
      {error && <Alert type="error" showIcon message={error} />}
      {loadError && <Alert type="error" showIcon message={loadError}
        action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
      <Form form={form} layout="vertical" onFinish={save} disabled={!editor || loading || saving || stale}>
        <Form.List name="items">
          {(fields, { add, remove }) => <>
            {fields.map((field, index) => {
              const existing = form.getFieldValue(['items', field.name]) as ItemFields | undefined;
              return (
                <Space key={field.key} align="baseline" wrap>
                  {existing?.id ? <>
                    <Form.Item name={[field.name, 'id']} hidden><Input /></Form.Item>
                    <Form.Item label={`도서 ${index + 1}`}>
                      <span>{existing.title}</span>
                    </Form.Item>
                  </> : <Form.Item name={[field.name, 'bookId']} label={`도서 ${index + 1}`} rules={[{ required: true }]}>
                    <Select options={options} showSearch optionFilterProp="label" style={{ width: 240 }} />
                  </Form.Item>}
                  <Form.Item name={[field.name, 'quantity']} label={`부수 ${index + 1}`}
                    rules={[{ required: true, type: 'integer', min: 1, max: 2147483647 }]}>
                    <InputNumber min={1} max={2147483647} precision={0} />
                  </Form.Item>
                  <Form.Item name={[field.name, 'unitPrice']} label={`주문 단가 ${index + 1}`}
                    rules={[{ required: true }, { pattern: /^\d{1,18}$/, message: '0 이상의 원 단위 금액을 입력하세요.' }]}>
                    <InputNumber stringMode min="0" max="999999999999999999" precision={0} style={{ width: 150 }} />
                  </Form.Item>
                  <Button onClick={() => remove(field.name)}>품목 제거</Button>
                </Space>
              );
            })}
            <Button disabled={fields.length >= 100 || options.length === 0} onClick={() => add({ quantity: 1 })}>
              도서 추가
            </Button>
          </>}
        </Form.List>
      </Form>
    </Modal>
  );
}
