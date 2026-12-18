import { useEffect, useState } from 'react';
import { Alert, Button, Checkbox, Modal, Select, Space, Tag } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CommonDataGrid, type GridColumnMeta } from '../../components/CommonDataGrid/CommonDataGrid';
import { useGridCsv } from '../../components/CommonDataGrid/useGridCsv';
import type { ApiPageResponse } from '../../types/api';

interface TaskRow {
  id: string;
  source: 'EDUCATION' | 'PLATFORM';
  organization: string;
  subject: string;
  taskType: string;
  dueDate: string | null;
  owner: string | null;
  status: string;
  overdue: boolean;
  settlementDelayed: boolean | null;
  version: number;
  renewalLeadDays: number | null;
}

const statusLabels: Record<string, string> = {
  UNKNOWN: '미확인', PLANNED: '예정', IN_PROGRESS: '진행', COMPLETED: '완료', NOT_APPLICABLE: '해당 없음',
};
const statusOptions = Object.entries(statusLabels).map(([value, label]) => ({ value, label }));
const taskLabels: Record<string, string> = {
  INSTRUCTOR_CONTRACT: '강사 계약',
  BOOK_ORDER: '교재 발주',
  LMS_SETUP: 'LMS 개설',
  TRAINING_NOTICE: '교육 안내',
  ATTENDANCE_REVIEW: '출결 확인',
  COURSE_COMPLETION: '수료 처리',
  SATISFACTION_SURVEY: '만족도 조사',
  RESULT_REPORT: '결과보고',
  TAX_INVOICE: '계산서 발행',
  PAYMENT_RECEIPT: '입금',
  INSTRUCTOR_PAYMENT_DUE: '강사료 지급',
  PERFORMANCE_CERTIFICATE: '실적증명',
};
const endpoint = '/api/tasks';

export function TaskChecklistPage({ runId }: { runId?: string }) {
  const { hasPermission } = useAuth();
  const canUpdate = hasPermission('TASK', 'UPDATE');
  const canReadFinance = hasPermission('COURSE_RUN', 'READ') && hasPermission('COURSE_RUN', 'READ_FINANCE');
  const [result, setResult] = useState<ApiPageResponse<TaskRow>>();
  const { rememberQuery, onExportCsv } = useGridCsv(endpoint);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [keyword, setKeyword] = useState('');
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState<string>();
  const [overdue, setOverdue] = useState(false);
  const [settlementDelayedOnly, setSettlementDelayedOnly] = useState(false);
  const [mine, setMine] = useState(false);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [sort, setSort] = useState('dueDate,asc');
  const [refresh, setRefresh] = useState(0);
  const [editor, setEditor] = useState<TaskRow>();
  const [nextStatus, setNextStatus] = useState<string>();
  const [saving, setSaving] = useState(false);
  const [stale, setStale] = useState(false);
  const [saveError, setSaveError] = useState('');
  const latestTask = stale && !loading && editor ? result?.rows.find((row) => row.id === editor.id) : undefined;
  let conflictMessage: string | undefined;
  if (stale && loading) conflictMessage = '최신 업무 목록을 불러오는 중입니다.';
  else if (latestTask) conflictMessage = '최신 상태를 확인한 후 변경할 상태를 다시 선택하세요.';
  else if (stale && error) conflictMessage = '최신 업무 목록을 불러오지 못했습니다.';
  else if (stale) conflictMessage = '현재 목록에 이 업무가 없습니다. 창을 닫고 검색 조건을 확인하세요.';

  useEffect(() => {
    const controller = new AbortController();
    const query = new URLSearchParams({ keyword: search, overdue: String(overdue), page: String(page),
      size: String(pageSize), sort });
    if (status) query.set('status', status);
    if (canReadFinance && settlementDelayedOnly) query.set('settlementDelayedOnly', 'true');
    if (mine) query.set('mine', 'true');
    if (runId) query.set('runId', runId);
    setLoading(true);
    setError('');
    apiRequest<ApiPageResponse<TaskRow>>(`${endpoint}?${query}`, { signal: controller.signal })
      .then((response) => {
        if (controller.signal.aborted) return;
        if (page > 1 && !response.rows.length) setPage(1);
        rememberQuery(query);
        setResult(response);
      })
      .catch((cause: unknown) => {
        if (controller.signal.aborted) return;
        setResult(undefined);
        setError(cause instanceof ApiClientError ? cause.message : '업무 목록을 불러오지 못했습니다.');
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [search, status, overdue, mine, page, pageSize, sort, refresh, runId, canReadFinance, settlementDelayedOnly]);

  function openEditor(row: TaskRow) {
    setEditor(row);
    setNextStatus(statusLabels[row.status] ? row.status : undefined);
    setSaveError('');
    setStale(false);
  }

  async function changeStatus() {
    if (!editor || !nextStatus || saving || stale || nextStatus === editor.status) return;
    setSaving(true);
    setSaveError('');
    try {
      await apiRequest<void>(`${endpoint}/${editor.id}`, {
        method: 'PATCH', body: JSON.stringify({ status: nextStatus, version: editor.version }),
      });
      setEditor(undefined);
      setRefresh((value) => value + 1);
    } catch (cause) {
      setSaveError(cause instanceof ApiClientError ? cause.message : '업무 상태를 저장하지 못했습니다.');
      if (cause instanceof ApiClientError && cause.status === 409) {
        setStale(true);
        setRefresh((value) => value + 1);
      }
    } finally {
      setSaving(false);
    }
  }

  const columns: GridColumnMeta<TaskRow>[] = [
    { key: 'taskType', title: '업무', align: 'left',
      renderCell: (row) => row.taskType === 'PLATFORM_RENEWAL_NOTICE'
        ? `플랫폼 갱신 · ${row.renewalLeadDays}일 전` : taskLabels[row.taskType] ?? row.taskType },
    { key: 'organization', title: '기관', align: 'left' },
    { key: 'subject', title: '교육·계약', align: 'left' },
    { key: 'source', title: '구분', align: 'center', width: 95,
      renderCell: (row) => row.source === 'EDUCATION' ? '교육' : '플랫폼' },
    { key: 'dueDate', title: '기한', align: 'center', sortable: true, width: 145,
      renderCell: (row) => <Space>{row.dueDate ?? '미정'}{row.overdue && <Tag color="red">지연</Tag>}</Space> },
    { key: 'owner', title: '담당자', align: 'left', width: 120 },
    { key: 'status', title: '상태', align: 'center', width: 100,
      renderCell: (row) => <Tag>{statusLabels[row.status] ?? row.status}</Tag> },
  ];
  const visibleColumns = runId ? columns.filter(({ key }) => !['organization', 'subject', 'source'].includes(key)) : columns;
  if (canReadFinance) visibleColumns.push({ key: 'settlementDelayed', title: '정산 지연', align: 'center', width: 130,
    renderCell: (row) => row.settlementDelayed ? <Tag color="red">✓ 정산 지연</Tag> : '—' });
  if (canUpdate) visibleColumns.push({ key: 'actions', title: '관리', align: 'center', width: 110,
    renderCell: (row) => <Button size="small" disabled={loading} onClick={() => openEditor(row)}>상태 변경</Button> });

  return <>
    {error && <Alert type="error" showIcon message={error}
      action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
    <CommonDataGrid menuKey="tasks" historyType={runId ? 'course-run' : undefined} columns={visibleColumns}
      canDownload={hasPermission('TASK', 'DOWNLOAD') && (!(runId || canReadFinance) || hasPermission('COURSE_RUN', 'DOWNLOAD'))}
      onExportCsv={onExportCsv}
      printFilters={[search && `검색어 ${search}`, status && statusLabels[status], mine && '내 담당만', overdue && '기한 초과',
        canReadFinance && settlementDelayedOnly && '정산 지연']}
      rows={result?.rows ?? []} totalCount={result?.totalCount ?? 0}
      page={page} pageSize={pageSize} sort={sort} keyword={keyword} loading={loading} loadFailed={!!error}
      onKeywordChange={(value) => setKeyword(value.slice(0, 200))}
      onSearchSubmit={() => { setSearch(keyword.trim()); setPage(1); setRefresh((value) => value + 1); }}
      onPageChange={setPage} onPageSizeChange={(value) => { setPageSize(value); setPage(1); }}
      onSortChange={(value) => { setSort(value); setPage(1); }}
      filters={<Space>
        <Select aria-label="업무 상태" placeholder="전체 상태" allowClear style={{ width: 125 }}
          value={status} options={statusOptions} onChange={(value) => { setStatus(value); setPage(1); }} />
        <Checkbox checked={mine} onChange={(event) => { setMine(event.target.checked); setPage(1); }}>내 담당만</Checkbox>
        <Checkbox checked={overdue} onChange={(event) => { setOverdue(event.target.checked); setPage(1); }}>기한 초과만</Checkbox>
        {canReadFinance && <Checkbox checked={settlementDelayedOnly} onChange={(event) => {
          setSettlementDelayedOnly(event.target.checked); setPage(1);
        }}>정산 지연만</Checkbox>}
      </Space>} />
    <Modal open={!!editor} title={editor ? `${editor.subject} · 상태 변경` : '상태 변경'}
      okText="저장" cancelText="닫기" onOk={() => void changeStatus()} confirmLoading={saving}
      okButtonProps={{ disabled: !nextStatus || stale || nextStatus === editor?.status }}
      onCancel={() => { if (!saving) setEditor(undefined); }}>
      {saveError && <Alert type="error" showIcon message={saveError}
        description={conflictMessage}
        action={<>
          {latestTask && <Button size="small" onClick={() => openEditor(latestTask)}>최신 상태 불러오기</Button>}
          {stale && !loading && error && <Button size="small" onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>}
        </>} />}
      <Select aria-label="변경할 업무 상태" placeholder="업무 상태 선택" style={{ width: '100%' }}
        value={nextStatus} options={statusOptions} onChange={setNextStatus} disabled={saving || stale} />
    </Modal>
  </>;
}
