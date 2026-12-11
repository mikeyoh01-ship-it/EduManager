import { useEffect, useState } from 'react';
import { Alert, Button, DatePicker, Modal, Space, Table } from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import { ApiClientError, apiRequest } from '../../api/client';

const deadlineLabels = {
  PAYMENT_RECEIPT: '입금',
  INSTRUCTOR_PAYMENT_DUE: '강사료 지급',
  PERFORMANCE_CERTIFICATE: '실적증명',
};
type DeadlineType = keyof typeof deadlineLabels;
const deadlineTypes = Object.keys(deadlineLabels) as DeadlineType[];

interface Deadline {
  type: DeadlineType;
  dueDate: string | null;
  status: string;
  version: number;
}

interface DeadlineDetails {
  editable: boolean;
  deadlines: Deadline[];
}

interface Row {
  type: DeadlineType;
  deadline?: Deadline;
}

export function ContractDeadlineModal({ runId, courseName, canUpdate, onClose }: {
  runId: string;
  courseName: string;
  canUpdate: boolean;
  onClose: () => void;
}) {
  const endpoint = `/api/course-runs/${runId}/contract-deadlines`;
  const [details, setDetails] = useState<DeadlineDetails>();
  const [editor, setEditor] = useState<DeadlineType>();
  const [date, setDate] = useState<Dayjs | null>(null);
  const [error, setError] = useState('');
  const [loadError, setLoadError] = useState('');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    const request = new AbortController();
    apiRequest<DeadlineDetails>(endpoint, { signal: request.signal })
      .then((result) => {
        if (request.signal.aborted) return;
        setDetails(result);
        setLoadError('');
      })
      .catch((cause: unknown) => {
        if (request.signal.aborted) return;
        setDetails(undefined);
        setLoadError(cause instanceof ApiClientError ? cause.message : '계약 기한을 불러오지 못했습니다.');
      })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [endpoint, revision]);

  function reload() {
    setEditor(undefined);
    setLoading(true);
    setRevision((value) => value + 1);
  }

  async function save(row: Row) {
    if (editor !== row.type || saving || loading) return;
    setSaving(true);
    setError('');
    try {
      await apiRequest<void>(`${endpoint}/${row.type}`, {
        method: 'PUT',
        body: JSON.stringify({ dueDate: date?.format('YYYY-MM-DD') ?? null, version: row.deadline?.version ?? null }),
      });
      reload();
    } catch (cause) {
      setError(cause instanceof ApiClientError ? cause.message : '계약 기한을 저장하지 못했습니다.');
      if (cause instanceof ApiClientError && cause.status === 409) reload();
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal open title={`${courseName} · 계약 기한`} width={660} footer={null}
      closable={!saving} onCancel={() => { if (!saving) onClose(); }}>
      {error && <Alert showIcon type="error" message={error} />}
      {loadError && <Alert showIcon type="error" message={loadError}
        action={<Button size="small" loading={loading} disabled={saving} onClick={reload}>다시 시도</Button>} />}
      <Table<Row> rowKey="type" size="small" loading={loading} pagination={false}
        dataSource={details ? deadlineTypes.map((type) => ({
          type, deadline: details.deadlines.find((item) => item.type === type),
        })) : []}
        columns={[
          { title: '업무', key: 'type', render: (_, row) => deadlineLabels[row.type] },
          { title: '계약 기한', key: 'dueDate', render: (_, row) => editor === row.type
            ? <DatePicker aria-label={`${deadlineLabels[row.type]} 기한`} value={date} onChange={setDate} disabled={saving} />
            : row.deadline?.dueDate ?? '미정' },
          { title: '관리', key: 'actions', render: (_, row) => {
            if (!canUpdate || !details?.editable) return null;
            if (row.deadline?.status === 'COMPLETED') return '완료';
            if (row.deadline?.status === 'NOT_APPLICABLE') return '해당 없음';
            if (editor === row.type) return <Space>
              <Button size="small" type="primary" loading={saving} disabled={!row.deadline && !date}
                onClick={() => void save(row)}>저장</Button>
              <Button size="small" disabled={saving} onClick={() => setEditor(undefined)}>취소</Button>
            </Space>;
            return <Button size="small" disabled={loading || !!editor}
              onClick={() => {
                setError('');
                setDate(row.deadline?.dueDate ? dayjs(row.deadline.dueDate) : null);
                setEditor(row.type);
              }}>{row.deadline ? '변경' : '등록'}</Button>;
          } },
        ]} />
    </Modal>
  );
}
