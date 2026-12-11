import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, Input, Modal, Table } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface ShipmentFields {
  shippedAt: string;
  method?: string;
  trackingNumber?: string;
}

interface Shipment {
  id: string;
  shippedAt: string | null;
  method: string | null;
  trackingNumber: string | null;
  status: string;
}

const statusLabels: Record<string, string> = { SHIPPED: '출고', PENDING: '대기', DELIVERED: '배송 완료', CANCELLED: '취소' };

export function BookShipmentModal({ orderId, canRegister, onClose, onSaved }: {
  orderId: string;
  canRegister: boolean;
  onClose: () => void;
  onSaved: () => void;
}) {
  const [form] = Form.useForm<ShipmentFields>();
  const [rows, setRows] = useState<Shipment[]>([]);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [loadError, setLoadError] = useState('');
  const [refresh, setRefresh] = useState(0);
  const [saveError, setSaveError] = useState('');
  const inFlight = useRef(false);
  const key = useRef<string | undefined>(undefined);
  const endpoint = `/api/book-orders/${orderId}/shipments`;

  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setLoadError('');
    setRows([]);
    apiRequest<Shipment[]>(endpoint, { signal: request.signal })
      .then((data) => { if (!request.signal.aborted) setRows(data); })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) {
          setLoadError(cause instanceof ApiClientError ? cause.message : '출고 이력을 불러오지 못했습니다.');
        }
      })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [endpoint, refresh]);

  async function save(values: ShipmentFields) {
    if (!canRegister || inFlight.current || loading || loadError) return;
    inFlight.current = true;
    setSaving(true);
    setSaveError('');
    try {
      key.current ??= crypto.randomUUID();
      const shipment = await apiRequest<Shipment>(endpoint, {
        method: 'POST',
        headers: { 'Idempotency-Key': key.current },
        body: JSON.stringify(values),
      });
      setRows((current) => [shipment, ...current.filter((row) => row.id !== shipment.id)]
        .sort((a, b) => (b.shippedAt ?? '').localeCompare(a.shippedAt ?? '') || a.id.localeCompare(b.id)));
      key.current = undefined;
      form.resetFields();
      onSaved();
    } catch (cause) {
      setSaveError(cause instanceof ApiClientError ? cause.message : '출고를 등록하지 못했습니다.');
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  return (
    <Modal open title="교재 출고 이력" width={720} footer={null}
      onCancel={() => { if (!inFlight.current) onClose(); }}>
      {loadError && <Alert type="error" showIcon message={loadError}
        action={<Button size="small" disabled={loading || saving} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
      <Table rowKey="id" size="small" dataSource={rows} loading={loading} pagination={{ pageSize: 10 }}
        locale={{ emptyText: loadError ? '출고 이력을 확인할 수 없습니다.' : '등록된 출고 기록이 없습니다.' }} columns={[
          { title: '출고 일시 (한국시간)', dataIndex: 'shippedAt',
            render: (value: string | null) => value ? value.replace('T', ' ').slice(0, 16) : '미확인' },
          { title: '배송 방법', dataIndex: 'method' },
          { title: '운송장 번호', dataIndex: 'trackingNumber' },
          { title: '상태', dataIndex: 'status', render: (value: string) => statusLabels[value] ?? value },
        ]} />
      {canRegister && <>
        {saveError && <Alert type="error" showIcon message={saveError} />}
        <Form form={form} layout="vertical" onFinish={save} disabled={loading || saving || Boolean(loadError)}
          onValuesChange={() => { key.current = undefined; }}>
          <Form.Item name="shippedAt" label="출고 일시 (한국시간)" rules={[{ required: true }]}>
            <Input type="datetime-local" />
          </Form.Item>
          <Form.Item name="method" label="배송 방법"><Input maxLength={100} /></Form.Item>
          <Form.Item name="trackingNumber" label="운송장 번호"><Input maxLength={100} /></Form.Item>
          <Button type="primary" htmlType="submit" loading={saving}>출고 등록</Button>
        </Form>
      </>}
    </Modal>
  );
}
