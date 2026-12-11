import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Descriptions, Form, Input, InputNumber, Modal, Select, Space, Table } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface Invoice {
  id: string;
  invoiceNo: string | null;
  issuedOn: string | null;
  dueDate: string | null;
  status: string;
  amount: string;
  allocated: string;
  adjustmentReason?: string;
  replacementId?: string;
}
interface Receipt {
  id: string;
  invoiceId: string;
  receivedAt: string;
  status: string;
  effective: boolean;
  allocated: string;
  adjustable?: boolean;
  adjustmentReason?: string;
  replacementId?: string;
}
interface Ledger {
  organizationName: string;
  serviceName: string | null;
  contractAmount: string | null;
  billed: string;
  received: string;
  receivable: string;
  invoices: Invoice[];
  receipts: Receipt[];
}
interface Fields {
  amount: string;
  invoiceNo?: string;
  issuedOn?: string;
  dueDate?: string;
  receivedAt?: string;
  referenceNo?: string;
  reason?: string;
  allocations?: { invoiceId: string; amount: string }[];
}

type Adjustment = { kind: 'invoice-adjust' | 'receipt-adjust'; id: string; replace: boolean };
type Editor = 'invoice' | 'batch' | Invoice | Adjustment;

const formatWon = (value: string | null) => value == null ? '미확인' : `${BigInt(value).toLocaleString('ko-KR')}원`;
const seoulTime = new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'short', timeStyle: 'short' });
const invoiceName = (row: Invoice) => row.invoiceNo || row.id.slice(0, 8);
const remaining = (row: Invoice) => BigInt(row.amount) - BigInt(row.allocated);

export function PlatformBillingModal({ contractId, canRegister, canAdjust = false, onClose }: {
  contractId: string;
  canRegister: boolean;
  canAdjust?: boolean;
  onClose: () => void;
}) {
  const [ledger, setLedger] = useState<Ledger>();
  const [target, setTarget] = useState<Editor>();
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [saveError, setSaveError] = useState('');
  const [refresh, setRefresh] = useState(0);
  const [form] = Form.useForm<Fields>();
  const inFlight = useRef(false);
  const key = useRef<string | undefined>(undefined);
  const endpoint = `/api/platform-contracts/${contractId}/billing`;

  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setError('');
    apiRequest<Ledger>(endpoint, { signal: request.signal })
      .then((data) => { if (!request.signal.aborted) setLedger(data); })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) setError(cause instanceof ApiClientError ? cause.message : '청구·입금 원장을 불러오지 못했습니다.');
      })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [endpoint, refresh]);

  function start(next?: Editor) {
    setTarget(next);
    setSaveError('');
    key.current = undefined;
    form.resetFields();
    if (next === 'batch' || (typeof next === 'object' && 'kind' in next && next.kind === 'receipt-adjust' && next.replace)) {
      form.setFieldValue('allocations', [{}]);
    }
  }

  async function save(values: Fields) {
    if (!target || inFlight.current || loading || error) return;
    let path: string;
    let payload: object;
    const invoice = { invoiceNo: values.invoiceNo, issuedOn: values.issuedOn, dueDate: values.dueDate || null, amount: values.amount };
    const receipt = { referenceNo: values.referenceNo, receivedAt: `${values.receivedAt}+09:00`, amount: values.amount };
    const batch = { ...receipt, allocations: values.allocations };
    if (target === 'invoice') {
      path = '/invoices';
      payload = invoice;
    } else if (target === 'batch') {
      path = '/receipts';
      payload = batch;
    } else if ('kind' in target) {
      const invoiceAdjustment = target.kind === 'invoice-adjust';
      path = `/${invoiceAdjustment ? 'invoices' : 'receipts'}/${target.id}/adjustments`;
      payload = { reason: values.reason, replacement: target.replace ? (invoiceAdjustment ? invoice : batch) : undefined };
    } else {
      path = `/invoices/${target.id}/receipts`;
      payload = receipt;
    }
    inFlight.current = true;
    setSaving(true);
    setSaveError('');
    try {
      key.current ??= crypto.randomUUID();
      await apiRequest(endpoint + path, {
        method: 'POST', headers: { 'Idempotency-Key': key.current }, body: JSON.stringify(payload),
      });
      start();
      setRefresh((value) => value + 1);
    } catch (cause) {
      setSaveError(cause instanceof ApiClientError ? cause.message : '원장에 저장하지 못했습니다.');
      if (cause instanceof ApiClientError && cause.code === 'PLATFORM_RECEIPT_EXCEEDS_BALANCE') {
        setRefresh((value) => value + 1);
      }
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  const adjustment = typeof target === 'object' && 'kind' in target ? target : undefined;
  const targetInvoice = typeof target === 'object' && !('kind' in target)
    ? ledger?.invoices.find(({ id }) => id === target.id) : undefined;
  const invoiceFields = target === 'invoice' || (adjustment?.kind === 'invoice-adjust' && adjustment.replace);
  const entryFields = !adjustment || adjustment.replace;
  const batchFields = target === 'batch' || (adjustment?.kind === 'receipt-adjust' && adjustment.replace);
  const choices = (ledger?.invoices ?? []).filter((invoice) => invoice.status === 'CONFIRMED'
    && (adjustment || remaining(invoice) > 0n)).map((invoice) => ({ value: invoice.id, label: invoiceName(invoice) }));

  return (
    <Modal open title="플랫폼 청구·입금" width={920} footer={null}
      onCancel={() => { if (!inFlight.current) onClose(); }}>
      {error && <Alert type="error" showIcon message={error}
        description={ledger ? '아래 원장은 마지막으로 조회한 내용입니다. 최신 잔액을 확인하려면 다시 시도해 주세요.' : undefined}
        action={<Button size="small" disabled={loading || saving} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
      {ledger && <Descriptions size="small" title={[ledger.organizationName, ledger.serviceName].filter(Boolean).join(' · ')}
        column={{ xs: 1, sm: 2, lg: 4 }}>
        <Descriptions.Item label="계약금액">{formatWon(ledger.contractAmount)}</Descriptions.Item>
        <Descriptions.Item label="확정 청구액">{formatWon(ledger.billed)}</Descriptions.Item>
        <Descriptions.Item label="배분 입금액">{formatWon(ledger.received)}</Descriptions.Item>
        <Descriptions.Item label="미수금">{formatWon(ledger.receivable)}</Descriptions.Item>
      </Descriptions>}
      {canRegister && <Space>
        <Button type="primary" disabled={loading || saving || Boolean(error)} onClick={() => start('invoice')}>청구 등록</Button>
        <Button disabled={loading || saving || Boolean(error) || !ledger?.invoices.some((row) => row.status === 'CONFIRMED' && remaining(row) > 0n)}
          onClick={() => start('batch')}>복수 청구 입금 등록</Button>
      </Space>}
      {saveError && <Alert type="error" showIcon message={saveError} />}
      <Form form={form} layout="vertical" onFinish={save} disabled={loading || saving || Boolean(error)}
        onValuesChange={() => { key.current = undefined; }}>
        {target && <>
          {targetInvoice && <p>청구 {invoiceName(targetInvoice)} · 잔액 {formatWon(remaining(targetInvoice).toString())}</p>}
          <Space align="start" wrap>
            {adjustment && <Form.Item name="reason" label={adjustment.replace ? '정정 사유' : '취소 사유'}
              rules={[{ required: true, whitespace: true }]}><Input.TextArea maxLength={300} /></Form.Item>}
            {entryFields && (invoiceFields ? <>
              <Form.Item name="invoiceNo" label="청구 번호"><Input maxLength={100} /></Form.Item>
              <Form.Item name="issuedOn" label="청구일" rules={[{ required: true }]}><Input type="date" /></Form.Item>
              <Form.Item name="dueDate" label="납부기한"><Input type="date" /></Form.Item>
            </> : <>
              <Form.Item name="receivedAt" label="입금 일시 (한국시간)" rules={[{ required: true }]}>
                <Input type="datetime-local" />
              </Form.Item>
              <Form.Item name="referenceNo" label="입금 참조번호"><Input maxLength={100} /></Form.Item>
            </>)}
            {entryFields && <Form.Item name="amount" label={invoiceFields ? '청구액 (원)' : '입금액 (원)'}
              rules={[{ required: true }]}>
              <InputNumber stringMode min="1" max="999999999999999999" precision={0} />
            </Form.Item>}
          </Space>
          {batchFields && <Form.List name="allocations">
            {(fields, { add, remove }) => <>
              {fields.map((field, index) => <Space key={field.key} wrap align="baseline">
                <Form.Item name={[field.name, 'invoiceId']} label={`청구 ${index + 1}`} rules={[{ required: true }]}>
                  <Select options={choices} showSearch optionFilterProp="label" style={{ width: 240 }} />
                </Form.Item>
                <Form.Item name={[field.name, 'amount']} label="배분액 (원)" rules={[{ required: true }]}>
                  <InputNumber stringMode min="1" max="999999999999999999" precision={0} />
                </Form.Item>
                {fields.length > 1 && <Button onClick={() => remove(field.name)}>제거</Button>}
              </Space>)}
              <Button disabled={fields.length >= Math.min(choices.length, 50)} onClick={() => add()}>청구 추가</Button>
            </>}
          </Form.List>}
            <Form.Item label=" " colon={false}>
              <Space>
                <Button type="primary" htmlType="submit" loading={saving}>
                  {adjustment ? (adjustment.replace ? '정정 저장' : '취소 저장') : '저장'}
                </Button>
                <Button onClick={() => start()}>닫기</Button>
              </Space>
            </Form.Item>
        </>}
      </Form>
      <Table<Invoice> rowKey="id" size="small" dataSource={ledger?.invoices ?? []} loading={loading}
        pagination={{ pageSize: 10 }} locale={{ emptyText: error && !ledger ? '청구 내역을 확인할 수 없습니다.' : '등록된 청구가 없습니다.' }} columns={[
          { title: '청구 번호', render: (_, row) => invoiceName(row) },
          { title: '청구일', dataIndex: 'issuedOn' },
          { title: '납부기한', dataIndex: 'dueDate' },
          { title: '상태', render: (_, row) => row.adjustmentReason
            ? <span title={row.adjustmentReason}>{row.replacementId ? '정정' : '취소'}</span>
            : row.status === 'CONFIRMED' ? '확정' : row.status },
          { title: '청구액', dataIndex: 'amount', align: 'right', render: formatWon },
          { title: '입금액', dataIndex: 'allocated', align: 'right', render: formatWon },
          { title: '잔액', align: 'right', render: (_, row) =>
            row.status === 'CONFIRMED' ? formatWon(remaining(row).toString()) : '—' },
          ...(canRegister || canAdjust ? [{ title: '관리', render: (_: unknown, row: Invoice) => (
            row.status === 'CONFIRMED' && <Space wrap>
              {canRegister && <Button size="small" disabled={loading || saving || Boolean(error) || remaining(row) <= 0n}
                onClick={() => start(row)}>입금 등록</Button>}
              {canAdjust && BigInt(row.allocated) === 0n && <>
                {canRegister && <Button size="small" disabled={loading || saving || Boolean(error)}
                  onClick={() => start({ kind: 'invoice-adjust', id: row.id, replace: true })}>청구 정정</Button>}
                <Button size="small" danger disabled={loading || saving || Boolean(error)}
                  onClick={() => start({ kind: 'invoice-adjust', id: row.id, replace: false })}>청구 취소</Button>
              </>}
            </Space>
          ) }] : []),
        ]} />
      <Table<Receipt> rowKey={(row) => `${row.id}:${row.invoiceId}`} size="small" dataSource={ledger?.receipts ?? []}
        loading={loading} pagination={{ pageSize: 10 }}
        locale={{ emptyText: error && !ledger ? '입금 내역을 확인할 수 없습니다.' : '등록된 입금이 없습니다.' }} columns={[
          { title: '입금 일시 (한국시간)', dataIndex: 'receivedAt', render: (value: string) => seoulTime.format(new Date(value)) },
          { title: '청구 번호', render: (_, row) => {
            const invoice = ledger?.invoices.find(({ id }) => id === row.invoiceId);
            return invoice ? invoiceName(invoice) : row.invoiceId.slice(0, 8);
          } },
          { title: '배분액', dataIndex: 'allocated', align: 'right', render: formatWon },
          { title: '반영 상태', render: (_, row) => row.adjustmentReason
            ? <span title={row.adjustmentReason}>{row.replacementId ? '정정' : '취소'}</span>
            : row.effective ? '반영' : '제외' },
          ...(canAdjust ? [{ title: '관리', render: (_: unknown, row: Receipt) => (
            row.adjustable && ledger?.receipts.find(({ id }) => id === row.id) === row && <Space wrap>
              {canRegister && <Button size="small" disabled={loading || saving || Boolean(error)}
                onClick={() => start({ kind: 'receipt-adjust', id: row.id, replace: true })}>입금 정정</Button>}
              <Button size="small" danger disabled={loading || saving || Boolean(error)}
                onClick={() => start({ kind: 'receipt-adjust', id: row.id, replace: false })}>입금 취소</Button>
            </Space>
          ) }] : []),
        ]} />
    </Modal>
  );
}
