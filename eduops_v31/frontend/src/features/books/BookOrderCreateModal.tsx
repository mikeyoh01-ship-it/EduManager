import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, Input, InputNumber, Modal, Select, Space } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface Option { id: string; name: string }
interface RunOption extends Option { organizationId: string; businessYear: number }
interface Options {
  organizations: Option[];
  suppliers: Option[];
  books: Option[];
  years: number[];
  runs: RunOption[];
}
interface OrderForm {
  organizationId: string;
  runId?: string;
  supplierId: string;
  businessYear: number;
  orderDate: string;
  note?: string;
  items: { bookId: string; quantity: number; unitPrice: string }[];
}

function bookOption(option: Option) {
  return { label: option.name, value: option.id };
}

export function BookOrderCreateModal({ onClose, onCreate }: {
  onClose: () => void;
  onCreate: (year: number) => void;
}) {
  const [form] = Form.useForm<OrderForm>();
  const [options, setOptions] = useState<Options>();
  const [error, setError] = useState('');
  const [loadError, setLoadError] = useState('');
  const [refresh, setRefresh] = useState(0);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const inFlight = useRef(false);
  const key = useRef<string | undefined>(undefined);
  const organizationId = Form.useWatch('organizationId', form);
  const year = Form.useWatch('businessYear', form);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setLoadError('');
    apiRequest<Options>('/api/book-orders/options', { signal: controller.signal })
      .then((data) => {
        if (controller.signal.aborted) return;
        const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date());
        const currentYear = Number(today.slice(0, 4));
        setOptions(data);
        form.setFieldsValue({
          businessYear: data.years.includes(currentYear) ? currentYear : undefined,
          orderDate: today,
        });
      })
      .catch((cause: unknown) => {
        if (!controller.signal.aborted) {
          setLoadError(cause instanceof ApiClientError ? cause.message : '주문 등록 정보를 불러오지 못했습니다.');
        }
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [form, refresh]);

  async function save(values: OrderForm) {
    if (inFlight.current) return;
    inFlight.current = true;
    setSaving(true);
    setError('');
    try {
      key.current ??= crypto.randomUUID();
      await apiRequest<{ id: string }>('/api/book-orders', {
        method: 'POST',
        headers: { 'Idempotency-Key': key.current },
        body: JSON.stringify(values),
      });
      onCreate(values.businessYear);
    } catch (cause) {
      setError(cause instanceof ApiClientError ? cause.message : '교재 주문을 등록하지 못했습니다.');
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  const matchingRuns = options?.runs.filter((run) => run.organizationId === organizationId && run.businessYear === year);
  const canSave = Boolean(options?.organizations.length && options.suppliers.length && options.books.length && options.years.length);

  return (
    <Modal open title="교재 주문 등록" width={780} okText="등록" cancelText="취소" confirmLoading={saving}
      okButtonProps={{ disabled: loading || !canSave }} onOk={form.submit} onCancel={() => { if (!saving) onClose(); }}>
      {error && <Alert type="error" showIcon message={error} />}
      {loadError && <Alert type="error" showIcon message={loadError}
        action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
      {options && !canSave && <Alert type="warning" showIcon message="등록하려면 이용 가능한 기관, 공급처, 도서와 업무연도가 필요합니다." />}
      <Form form={form} layout="vertical" disabled={loading || saving || !options}
        initialValues={{ items: [{ quantity: 1 }] }} onFinish={save}
        onValuesChange={(changed: Partial<OrderForm>) => {
          key.current = undefined;
          if ('organizationId' in changed || 'businessYear' in changed) form.setFieldValue('runId', undefined);
        }}>
        <Form.Item name="organizationId" label="기관" rules={[{ required: true }]}>
          <Select showSearch optionFilterProp="label" options={options?.organizations.map(bookOption)} />
        </Form.Item>
        <Form.Item name="businessYear" label="업무연도" rules={[{ required: true }]}>
          <Select options={options?.years.map((value) => ({ value, label: value }))} />
        </Form.Item>
        <Form.Item name="runId" label="연결 교육">
          <Select allowClear showSearch optionFilterProp="label" placeholder="미분류"
            options={matchingRuns?.map(bookOption)} />
        </Form.Item>
        <Form.Item name="supplierId" label="공급처" rules={[{ required: true }]}>
          <Select showSearch optionFilterProp="label" options={options?.suppliers.map(bookOption)} />
        </Form.Item>
        <Form.Item name="orderDate" label="주문일" rules={[{ required: true }]}>
          <Input type="date" />
        </Form.Item>
        <Form.List name="items">
          {(fields, { add, remove }) => <>
            {fields.map((field) => (
              <Space key={field.key} align="baseline" wrap>
                <Form.Item name={[field.name, 'bookId']} label="도서" rules={[{ required: true }]}>
                  <Select showSearch optionFilterProp="label" options={options?.books.map(bookOption)} style={{ width: 250 }} />
                </Form.Item>
                <Form.Item name={[field.name, 'quantity']} label="부수" rules={[{ required: true, type: 'integer', min: 1, max: 2147483647 }]}>
                  <InputNumber min={1} max={2147483647} precision={0} />
                </Form.Item>
                <Form.Item name={[field.name, 'unitPrice']} label="주문 단가" rules={[
                  { required: true }, { pattern: /^\d{1,18}$/, message: '0 이상의 원 단위 금액을 입력하세요.' },
                ]}>
                  <InputNumber stringMode min="0" precision={0} style={{ width: 150 }} />
                </Form.Item>
                <Button disabled={fields.length === 1} onClick={() => remove(field.name)}>품목 삭제</Button>
              </Space>
            ))}
            <Button disabled={fields.length >= 100} onClick={() => add({ quantity: 1 })}>품목 추가</Button>
          </>}
        </Form.List>
        <Form.Item name="note" label="비고" style={{ marginTop: 16 }}>
          <Input.TextArea maxLength={2000} />
        </Form.Item>
      </Form>
    </Modal>
  );
}
