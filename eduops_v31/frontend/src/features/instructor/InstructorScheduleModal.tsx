import { useEffect, useState } from 'react';
import { Alert, Button, Modal, Table, Tag } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import type { ApiPageResponse } from '../../types/api';

interface ScheduleRow {
  assignmentId: string;
  sessionId: string | null;
  organizationName: string;
  courseName: string;
  courseStatus: string;
  runStart: string | null;
  runEnd: string | null;
  sessionTitle: string | null;
  startAt: string | null;
  endAt: string | null;
}

const dateTime = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', dateStyle: 'short', timeStyle: 'short', hourCycle: 'h23',
});

export function InstructorScheduleModal({ id, name, onClose }: {
  id: string;
  name: string;
  onClose: () => void;
}) {
  const [page, setPage] = useState(1);
  const [result, setResult] = useState<ApiPageResponse<ScheduleRow>>();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [refresh, setRefresh] = useState(0);

  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setError('');
    apiRequest<ApiPageResponse<ScheduleRow>>(`/api/instructors/${id}/schedule?page=${page}`, { signal: request.signal })
      .then((response) => { if (!request.signal.aborted) setResult(response); })
      .catch((cause: unknown) => {
        if (request.signal.aborted) return;
        setResult(undefined);
        setError(cause instanceof ApiClientError ? cause.message : '배정 일정을 불러오지 못했습니다.');
      })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [id, page, refresh]);

  return (
    <Modal open title={`${name} · 배정 일정 (한국시간)`} width={920} footer={null} onCancel={onClose}>
      {error && <Alert type="error" showIcon message={error}
        action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
      <Table<ScheduleRow>
        size="small" loading={loading} dataSource={result?.rows ?? []}
        rowKey={(row) => row.sessionId ? `${row.assignmentId}/${row.sessionId}` : row.assignmentId}
        pagination={{
          current: page, pageSize: result?.size ?? 20, total: result?.totalCount ?? 0,
          showSizeChanger: false, onChange: setPage,
        }}
        locale={{ emptyText: error ? '조회 결과를 표시할 수 없습니다.' : '조회 가능한 배정 일정이 없습니다.' }}
        scroll={{ x: 710 }}
        columns={[
          { title: '기관', dataIndex: 'organizationName' },
          { title: '과정', dataIndex: 'courseName', render: (value: string, row) => <>
            {value} {row.courseStatus === 'CANCELLED' && <Tag color="red">취소</Tag>}
          </> },
          { title: '교육 기간', key: 'runDates', render: (_, row) =>
            row.runStart && row.runEnd ? `${row.runStart} ~ ${row.runEnd}` : '기간 미정' },
          { title: '회차', key: 'session', render: (_, row) =>
            row.sessionId ? row.sessionTitle || '제목 없음' : '회차 미배정' },
          { title: '회차 시간', key: 'sessionTime', render: (_, row) =>
            row.startAt && row.endAt ? `${dateTime.format(new Date(row.startAt))} ~ ${dateTime.format(new Date(row.endAt))}` : '—' },
        ]}
      />
    </Modal>
  );
}
