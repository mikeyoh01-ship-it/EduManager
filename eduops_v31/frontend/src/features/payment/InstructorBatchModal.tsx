import { useRef, useState } from 'react';
import { Alert, Button, Checkbox, Modal, Space, Table } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { approvalIssue } from './InstructorPaymentWorkflowModal';
import type { PaymentRow } from './InstructorPaymentPage';
import { formatAmount } from './paymentAmounts';

export function InstructorBatchModal({ rows, seasons, onApproved, onRefresh, onClose }: {
  rows: PaymentRow[];
  seasons: Record<string, string>;
  onApproved: (period: string, batchNo: number, count: number) => void;
  onRefresh: () => void;
  onClose: () => void;
}) {
  const [selected, setSelected] = useState<PaymentRow[]>([]);
  const [confirmed, setConfirmed] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [uncertain, setUncertain] = useState(false);
  const [stale, setStale] = useState(false);
  const key = useRef<string | undefined>(undefined);
  const pending = useRef(false);
  const first = selected[0];
  const total = selected.reduce((sum, row) => sum + BigInt(row.netExpected!), 0n);
  const period = (row: PaymentRow) => row.businessYear + '년 ' + (seasons[row.seasonCode] ?? row.seasonCode);
  const differentPeriod = (row: PaymentRow) => first &&
    (first.businessYear !== row.businessYear || first.seasonCode !== row.seasonCode);
  const locked = saving || uncertain || stale;

  async function approve() {
    if (pending.current || !first || !confirmed || stale) return;
    pending.current = true;
    setSaving(true);
    setError('');
    try {
      key.current ??= crypto.randomUUID();
      const result = await apiRequest<{ batchNo: number; count: number }>('/api/instructor-payments/batches/approve', {
        method: 'POST', headers: { 'Idempotency-Key': key.current },
        body: JSON.stringify({ businessYear: first.businessYear, seasonCode: first.seasonCode,
          items: selected.map(({ id, version }) => ({ id, version })) }),
      });
      onApproved(period(first), result.batchNo, result.count);
    } catch (cause) {
      if (!(cause instanceof ApiClientError) || cause.status >= 500) {
        setUncertain(true);
        setError('처리 결과를 확인하지 못했습니다. 같은 요청으로 재시도하거나 목록을 새로고침하세요.');
      } else {
        setStale(true);
        setError(cause.message);
      }
    } finally {
      pending.current = false;
      setSaving(false);
    }
  }

  return <Modal open title="강사료 차수 일괄 승인" width={860} footer={null} maskClosable={false}
    closable={!saving} onCancel={() => { if (!saving) (uncertain || stale ? onRefresh : onClose)(); }}>
    <p>현재 페이지에서 검토가 끝난 건 중 본인 요청을 제외했습니다. 같은 연도·분기에서 최대 100건을 선택하세요.</p>
    <Table<PaymentRow> rowKey="id" size="small" pagination={false} scroll={{ y: 330 }} dataSource={rows}
      columns={[
        { title: '선택', key: 'select', width: 60, render: (_, row) => {
          const checked = selected.includes(row);
          return <Checkbox aria-label={row.payeeName + ' ' + row.purpose + ' 선택'} checked={checked}
            disabled={locked || !!approvalIssue(row, true) || differentPeriod(row) || (!checked && selected.length >= 100)}
            onChange={() => {
              setSelected(checked ? selected.filter(item => item !== row) : [...selected, row]);
              setConfirmed(false);
              key.current = undefined;
            }} />;
        } },
        { title: '기간', key: 'period', render: (_, row) => period(row) },
        { title: '기관', dataIndex: 'organizationName' },
        { title: '지급대상', dataIndex: 'payeeName' },
        { title: '지급사유', dataIndex: 'purpose' },
        { title: '실지급 예정액 (원)', key: 'amount', align: 'right', render: (_, row) => <>
          {formatAmount(row.netExpected)}{approvalIssue(row, true) && <div>{approvalIssue(row, true)}</div>}
        </> },
      ]} />
    <Space direction="vertical" style={{ marginTop: 16 }}>
      <strong>{first && period(first) + ' · '}{selected.length}건 · 실지급 예정액 합계 {total.toLocaleString('ko-KR')}원</strong>
      <Checkbox checked={confirmed} disabled={!first || locked} onChange={event => setConfirmed(event.target.checked)}>
        지급대상과 금액을 확인했습니다. 새 차수로 승인하며 실제 송금은 진행되지 않습니다.
      </Checkbox>
      {error && <Alert type="error" message={error} action={<Button disabled={saving} onClick={onRefresh}>목록 새로고침</Button>} />}
      <Button type="primary" loading={saving} disabled={!confirmed || !first || stale} onClick={() => void approve()}>
        {uncertain ? '같은 요청으로 재시도' : '선택 건 승인'}
      </Button>
    </Space>
  </Modal>;
}
