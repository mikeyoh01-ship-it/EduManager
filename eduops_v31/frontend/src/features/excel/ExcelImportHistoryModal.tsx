import { useEffect, useState } from 'react';
import { Alert, Button, Modal, Select, Space, Table, Tag } from 'antd';
import { apiRequest } from '../../api/client';

const outcomes = {
  VALIDATED: '검증 통과',
  VALIDATION_FAILED: '검증 실패',
  REGISTERED: '등록 완료',
  COMMIT_FAILED: '등록 실패',
};

interface HistoryEvent {
  id: string;
  occurredAt: string;
  actorName: string;
  template: string;
  outcome: keyof typeof outcomes;
  rowCount?: number | null;
  errorCount?: number | null;
}

interface HistoryPage {
  items: HistoryEvent[];
  hasNext: boolean;
}

interface Props {
  templates: { label: string; value: string }[];
  onClose: () => void;
}

export function ExcelImportHistoryModal({ templates, onClose }: Props) {
  const [template, setTemplate] = useState('');
  const [outcome, setOutcome] = useState('');
  const [page, setPage] = useState(1);
  const [retry, setRetry] = useState(0);
  const [data, setData] = useState<HistoryPage>();
  const [failed, setFailed] = useState(false);
  const loading = !data && !failed;

  useEffect(() => {
    const controller = new AbortController();
    const params = new URLSearchParams({ page: String(page) });
    if (template) params.set('template', template);
    if (outcome) params.set('outcome', outcome);
    setData(undefined);
    setFailed(false);
    void apiRequest<HistoryPage>(`/api/admin/excel-import/history?${params}`, {
      signal: controller.signal, cache: 'no-store',
    }).then((result) => {
      if (!controller.signal.aborted) setData(result);
    }).catch(() => {
      if (!controller.signal.aborted) setFailed(true);
    });
    return () => controller.abort();
  }, [template, outcome, page, retry]);

  return <Modal open title="엑셀 업로드 이력" onCancel={onClose} footer={null} width={900}>
    <Space direction="vertical" style={{ width: '100%' }}>
      <Space wrap>
        <Select aria-label="이력 양식" style={{ width: 175 }} value={template}
          options={[{ value: '', label: '전체 양식' }, ...templates]}
          onChange={(value) => { setTemplate(value); setPage(1); }} />
        <Select aria-label="처리 결과" style={{ width: 140 }} value={outcome}
          options={[{ value: '', label: '전체 결과' },
            ...Object.entries(outcomes).map(([value, label]) => ({ value, label }))]}
          onChange={(value) => { setOutcome(value); setPage(1); }} />
        <Button disabled={loading} onClick={() => setRetry(retry + 1)}>{failed ? '다시 조회' : '새로고침'}</Button>
      </Space>
      {failed ? <Alert type="error" showIcon message="업로드 이력을 불러오지 못했습니다." /> :
        <Table<HistoryEvent> rowKey="id" size="small" pagination={false} scroll={{ x: 740, y: 420 }}
          loading={loading} dataSource={data?.items ?? []} locale={{ emptyText: '조회된 이력이 없습니다.' }}
          columns={[
            { title: '처리 시각 (한국)', dataIndex: 'occurredAt', width: 220,
              render: (value: string) => new Date(value).toLocaleString('ko-KR', { timeZone: 'Asia/Seoul' }) },
            { title: '수행자', dataIndex: 'actorName' },
            { title: '양식', dataIndex: 'template', render: (value) => templates.find(t => t.value === value)?.label ?? value },
            { title: '결과', dataIndex: 'outcome', render: (value: HistoryEvent['outcome']) =>
              <Tag color={value.endsWith('FAILED') ? 'error' : 'success'}>{outcomes[value]}</Tag> },
            { title: '행 수', dataIndex: 'rowCount', align: 'right', render: value => value ?? '—' },
            { title: '오류 수', dataIndex: 'errorCount', align: 'right', render: value => value ?? '—' },
          ]} />}
      <Space>
        <Button disabled={loading || page === 1} onClick={() => setPage(page - 1)}>이전</Button>
        <span>{page}페이지</span>
        <Button disabled={!data?.hasNext} onClick={() => setPage(page + 1)}>다음</Button>
      </Space>
    </Space>
  </Modal>;
}
