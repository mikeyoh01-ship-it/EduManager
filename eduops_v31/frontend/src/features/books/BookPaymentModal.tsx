import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, Input, InputNumber, Modal, Select, Space, Table } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface Entry {
  id: string;
  paidAt: string;
  amount: string;
  allocated: string;
  remaining: string;
  allocatable: boolean;
  reversedAt?: string;
  reversalReason?: string;
  replacementPaymentId?: string;
}

interface History {
  entries: Entry[];
  candidates: { id: string; label: string }[];
}

interface Fields {
  amount: string;
  paidAt: string;
  reason?: string;
  allocations: { orderId: string; amount: string }[];
}

const formatWon = (value: string) => BigInt(value).toLocaleString('ko-KR');
const seoulDateTime = new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'short', timeStyle: 'short' });

export function BookPaymentModal({ orderId, canUpdate, onClose }: {
  orderId: string;
  canUpdate: boolean;
  onClose: () => void;
}) {
  const [form] = Form.useForm<Fields>();
  const [history, setHistory] = useState<History>();
  const [target, setTarget] = useState<'new' | Entry>();
  const [mode, setMode] = useState<'allocate' | 'reverse' | 'correct'>('allocate');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [loadError, setLoadError] = useState('');
  const [saveError, setSaveError] = useState('');
  const [saved, setSaved] = useState('');
  const [refresh, setRefresh] = useState(0);
  const inFlight = useRef(false);
  const key = useRef<string | undefined>(undefined);
  const historyEndpoint = `/api/book-orders/${orderId}/payments`;

  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setLoadError('');
    apiRequest<History>(historyEndpoint, { signal: request.signal })
      .then((data) => { if (!request.signal.aborted) setHistory(data); })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) setLoadError(cause instanceof ApiClientError ? cause.message : '결제 이력을 불러오지 못했습니다.');
      })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [historyEndpoint, refresh]);

  function start(next: 'new' | Entry, operation: typeof mode = 'allocate') {
    setTarget(next);
    setMode(operation);
    setSaveError('');
    setSaved('');
    key.current = undefined;
    form.resetFields();
    form.setFieldValue('allocations', [next === 'new' || operation === 'correct' ? { orderId } : {}]);
  }

  async function save(fields: Fields) {
    if (!canUpdate || !target || inFlight.current || loading || loadError) return;
    inFlight.current = true;
    setSaveError('');
    setSaving(true);
    try {
      key.current ??= crypto.randomUUID();
      const payment = { amount: fields.amount, paidAt: `${fields.paidAt}+09:00`, allocations: fields.allocations };
      let endpoint = '/api/book-payments';
      let payload: object = payment;
      if (target !== 'new') {
        endpoint = mode === 'allocate' ? `/api/payments/${target.id}/allocations` : `/api/book-payments/${target.id}/reversals`;
        payload = mode === 'allocate' ? { allocations: fields.allocations } : {
          reason: fields.reason, replacement: mode === 'correct' ? payment : undefined,
        };
      }
      await apiRequest(endpoint, {
        method: 'POST', headers: { 'Idempotency-Key': key.current }, body: JSON.stringify(payload),
      });
      key.current = undefined;
      setTarget(undefined);
      form.resetFields();
      setSaved(mode === 'reverse' ? '결제를 취소했습니다.' : mode === 'correct'
        ? '결제를 정정했습니다.' : '결제 배분을 저장했습니다.');
      setRefresh((value) => value + 1);
    } catch (cause) {
      setSaveError(cause instanceof ApiClientError ? cause.message : '결제를 저장하지 못했습니다.');
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  const choices = (history?.candidates ?? [])
    .filter(({ id }) => target === 'new' || mode === 'correct' || id !== orderId)
    .map(({ id, label }) => ({ value: id, label }));
  const canRegister = canUpdate && history?.candidates.some(({ id }) => id === orderId);

  return (
    <Modal open title="교재 결제 이력" width={850} footer={null}
      onCancel={() => { if (!inFlight.current) onClose(); }}>
      {loadError && <Alert type="error" showIcon message={loadError}
        description={history ? '아래 결제 이력은 마지막으로 조회한 내용입니다. 최신 상태를 확인하려면 다시 시도해 주세요.' : undefined}
        action={<Button size="small" disabled={loading || saving} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
      {saved && <Alert type="success" showIcon message={saved} />}
      <Table<Entry> rowKey="id" size="small" dataSource={history?.entries ?? []} loading={loading}
        pagination={{ pageSize: 10 }}
        locale={{ emptyText: loadError && !history ? '결제 이력을 확인할 수 없습니다.' : '등록된 결제가 없습니다.' }} columns={[
          { title: '결제 일시 (한국시간)', dataIndex: 'paidAt', render: (value: string) => seoulDateTime.format(new Date(value)) },
          { title: '총 결제액', dataIndex: 'amount', align: 'right', render: formatWon },
          { title: '이 주문 배분액', dataIndex: 'allocated', align: 'right', render: formatWon },
          { title: '결제 잔액', dataIndex: 'remaining', align: 'right', render: formatWon },
          { title: '상태', render: (_: unknown, entry: Entry) => entry.reversedAt
            ? <span title={entry.reversalReason}>{entry.replacementPaymentId ? '정정' : '취소'}</span>
            : entry.allocatable ? '확정' : '배분 불가' },
          ...(canUpdate ? [{ title: '관리', render: (_: unknown, entry: Entry) =>
            entry.allocatable && <Space wrap>
              <Button size="small" disabled={loading || saving || Boolean(loadError)
                || BigInt(entry.remaining) <= 0n || (history?.candidates.length ?? 0) < 2}
                onClick={() => start(entry)}>추가 배분</Button>
              <Button size="small" disabled={loading || saving || Boolean(loadError) || !canRegister}
                onClick={() => start(entry, 'correct')}>정정</Button>
              <Button size="small" danger disabled={loading || saving || Boolean(loadError)}
                onClick={() => start(entry, 'reverse')}>취소</Button>
            </Space> }] : []),
        ]} />
      {canRegister && <Button disabled={loading || saving || Boolean(loadError)} onClick={() => start('new')}>묶음 결제 등록</Button>}
      {saveError && <Alert type="error" showIcon message={saveError} />}
      <Form form={form} layout="vertical" onFinish={save} disabled={saving || loading || Boolean(loadError)}
        onValuesChange={() => { key.current = undefined; }}>
        {target && <>
          {mode !== 'allocate' && <>
            <Alert type="warning" showIcon message="원 결제에 연결된 모든 배분이 취소됩니다." />
            <Form.Item name="reason" label={mode === 'correct' ? '정정 사유' : '취소 사유'}
              rules={[{ required: true, whitespace: true }]}>
              <Input.TextArea maxLength={300} />
            </Form.Item>
          </>}
          {target === 'new' || mode === 'correct' ? <>
            <Form.Item name="paidAt" label="결제 일시 (한국시간)" rules={[{ required: true }]}>
              <Input type="datetime-local" />
            </Form.Item>
            <Form.Item name="amount" label="총 결제액 (원)" rules={[{ required: true }]}>
              <InputNumber stringMode min="1" max="999999999999999999" precision={0} />
            </Form.Item>
          </> : mode === 'allocate' && <p>추가 배분할 수 있는 잔액 {formatWon(target.remaining)}원</p>}
          {mode === 'reverse' ? <Button danger type="primary" htmlType="submit" loading={saving}>결제 취소 저장</Button>
            : <Form.List name="allocations">
            {(fields, { add, remove }) => <>
              {fields.map((field, index) => (
                <Space key={field.key} align="baseline" wrap>
                  <Form.Item name={[field.name, 'orderId']} label={`주문 ${index + 1}`} rules={[{ required: true }]}>
                    <Select disabled={target === 'new' && index === 0} options={choices} showSearch optionFilterProp="label" style={{ width: 320 }} />
                  </Form.Item>
                  <Form.Item name={[field.name, 'amount']} label="배분액 (원)" rules={[{ required: true }]}>
                    <InputNumber stringMode min="1" max="999999999999999999" precision={0} />
                  </Form.Item>
                  {fields.length > 1 && (target !== 'new' || index !== 0) && <Button onClick={() => remove(field.name)}>제거</Button>}
                </Space>
              ))}
              <Space>
                <Button disabled={fields.length >= 50 || fields.length >= choices.length} onClick={() => add()}>주문 추가</Button>
                <Button type="primary" htmlType="submit" loading={saving}>{mode === 'correct' ? '정정 저장' : '배분 저장'}</Button>
              </Space>
            </>}
          </Form.List>}
        </>}
      </Form>
    </Modal>
  );
}
