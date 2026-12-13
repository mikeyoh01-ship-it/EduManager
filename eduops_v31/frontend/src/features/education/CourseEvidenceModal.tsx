import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Modal, Space, Table } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface Evidence { id: string; originalName: string; sizeBytes: number; createdAt: string }

export function CourseEvidenceModal({ runId, courseName, canUpload, canDownload, onClose }: {
  runId: string; courseName: string; canUpload: boolean; canDownload: boolean; onClose: () => void;
}) {
  const [rows, setRows] = useState<Evidence[]>();
  const [reload, setReload] = useState(0);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);
  const [selection, setSelection] = useState<{ file: File; key: string }>();
  const pending = useRef<AbortController | null>(null);
  const input = useRef<HTMLInputElement>(null);
  const endpoint = '/api/attachments';

  useEffect(() => {
    const controller = new AbortController();
    setRows(undefined);
    setError('');
    apiRequest<Evidence[]>(endpoint + '?' + new URLSearchParams({ courseRunId: runId }), {
      signal: controller.signal, cache: 'no-store',
    }).then(data => { if (!controller.signal.aborted) setRows(data); })
      .catch(cause => {
        if (!controller.signal.aborted) setError(cause instanceof ApiClientError ? cause.message : '증빙 목록을 불러오지 못했습니다.');
      });
    return () => { controller.abort(); pending.current?.abort(); };
  }, [runId, reload]);

  async function transfer(row?: Evidence) {
    if (pending.current || !rows || (row ? !canDownload : !canUpload || !selection)) return;
    const request = new AbortController();
    pending.current = request;
    setBusy(true);
    setNotice('');
    setError('');
    try {
      if (row) {
        const blob = await apiRequest<Blob>(endpoint + '/' + row.id + '/download', {
          cache: 'no-store', signal: request.signal,
        });
        if (request.signal.aborted) return;
        const link = document.createElement('a');
        link.href = URL.createObjectURL(blob);
        link.download = row.originalName;
        try { link.click(); } finally { window.setTimeout(() => URL.revokeObjectURL(link.href), 1000); }
      } else if (selection) {
        const body = new FormData();
        body.set('courseRunId', runId);
        body.set('file', selection.file);
        await apiRequest<void>(endpoint, { method: 'POST', headers: { 'Idempotency-Key': selection.key },
          body, cache: 'no-store', signal: request.signal });
        if (request.signal.aborted) return;
        setSelection(undefined);
        if (input.current) input.current.value = '';
        setNotice('증빙을 등록했습니다.');
        setReload(value => value + 1);
      }
    } catch (cause) {
      if (!request.signal.aborted) setError(cause instanceof ApiClientError ? cause.message :
        row ? '다운로드하지 못했습니다.' : '등록 결과를 확인하지 못했습니다. 파일을 다시 선택하지 않고 재시도하세요.');
    } finally {
      pending.current = null;
      if (!request.signal.aborted) setBusy(false);
    }
  }

  return <Modal open title={courseName + ' · 증빙'} width={720} footer={null} closable={!busy}
    onCancel={() => { if (!busy) onClose(); }}>
    {notice && <Alert type="success" showIcon message={notice} />}
    {error && <Alert type="error" showIcon message={error}
      action={!rows && <Button onClick={() => setReload(v => v + 1)}>다시 조회</Button>} />}
    {canUpload && <>
      <p>PDF, JPG, PNG 파일 1개당 최대 5MB입니다. 파일명과 내용에 주민번호나 계좌정보를 넣지 마세요.</p>
      <Space wrap>
        <input ref={input} type="file" aria-label="증빙 파일" accept=".pdf,.png,.jpg,.jpeg" disabled={busy || !rows}
          onChange={event => {
            const file = event.target.files?.[0];
            setNotice('');
            setError('');
            setSelection(undefined);
            if (!file) return;
            if (!file.size || file.size > 5242880 || !/\.(pdf|jpe?g|png)$/i.test(file.name)) {
              setError('5MB 이하의 비어 있지 않은 PDF, JPG, PNG를 선택하세요.');
              event.target.value = '';
              return;
            }
            setSelection({ file, key: crypto.randomUUID() });
          }} />
        <Button type="primary" disabled={!selection || busy || !rows} onClick={() => void transfer()}>증빙 등록</Button>
      </Space>
    </>}
    <Table<Evidence> rowKey="id" size="small" dataSource={rows} pagination={{ pageSize: 10, hideOnSinglePage: true }}
      loading={!rows && !error} locale={{ emptyText: rows ? '등록된 증빙이 없습니다.' : '목록을 확인할 수 없습니다.' }}
      columns={[
        { title: '파일명', dataIndex: 'originalName' },
        { title: '크기', dataIndex: 'sizeBytes', render: (size: number) => Math.ceil(size / 1024) + ' KB' },
        { title: '등록일', dataIndex: 'createdAt', render: (date: string) =>
          new Date(date).toLocaleDateString('ko-KR', { timeZone: 'Asia/Seoul' }) },
        ...(canDownload ? [{ title: '받기', key: 'download', render: (_: unknown, row: Evidence) =>
          <Button size="small" disabled={busy} onClick={() => void transfer(row)}>다운로드</Button> }] : []),
      ]} />
  </Modal>;
}
