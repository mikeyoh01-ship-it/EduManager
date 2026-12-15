import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, Input, Modal, Select, Space, Table, Tag, Typography } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';

const endpoint = '/api/admin/migration-review';
const states = { PENDING: '대기', APPROVE: '승인', REJECT: '반려', BLOCKED: '원본 확인 필요' };
const outcomes = {
  HOLD: '검토 필요', READY_FOR_COMPARISON: '이관 결과 대기', MATCHED: '이관 결과 일치',
  DIFFERENCES: '이관 결과 불일치', INVALID_AFTER: '이관 결과 파일 또는 승인 해시 확인 필요',
};
type Mapping = { organization: string | null; instructors: string[]; course: string[] | null };
type Event = { decision: 'APPROVE' | 'REJECT'; revision: number; recordedAt: string;
  reviewerId: string; evidenceId: string; mapping: Mapping | null };
type Row = { locator: string; reasons: string[]; decision: keyof typeof states; revision: number;
  mapping: Mapping; history: Event[] };
type Group = 'education' | 'payments';
type Totals = Record<Group, { count: number; amount: string | null }>;
type Problem = { code: string; locator?: string; [field: string]: string | number | undefined };
type Report = { batch: string; status: keyof typeof outcomes; reviewSha256?: string; before: Totals;
  after?: Totals; delta?: Totals; queue: Row[]; blockers: Problem[]; differences?: Problem[] };
type Fields = { evidence: string; organization: string; instructors: string; code: string; version: string };
const reasons: Record<string, string> = {
  AMOUNT_MISMATCH: '금액 불일치', MAPPING_MISMATCH: '매핑 불일치', EXTRA_ROW: '추가 행', MISSING_ROW: '누락 행',
  SPECIAL_REVIEW: '특강 확인', FRACTIONAL_AMOUNT: '원 미만 금액', AMOUNT_MISSING_OR_INVALID: '금액 누락·형식 오류',
  MERGED_ROW: '병합 행', UNVERIFIED_CELL: '수식·셀 확인', ROW_KIND_CONFLICT: '행 구분 충돌',
  HEADER_NOT_FOUND: '헤더 없음', NO_DATA_ROWS: '데이터 없음', AMBIGUOUS_HEADER: '헤더 중복',
  INSTRUCTOR_ID_CONFLICT: '복수 강사와 단일 ID 충돌',
};
function reason(code: string) {
  const parts = /^(ORG|INSTRUCTOR|COURSE)_(.+)$/.exec(code);
  if (!parts) return reasons[code] ?? code;
  const group: Record<string, string> = { ORG: '기관', INSTRUCTOR: '강사', COURSE: '과정' };
  const kind: Record<string, string> = { MISSING: '정보 누락', AMBIGUOUS: '후보 중복', UNMATCHED: '미매칭',
    VERSION_MISMATCH: '버전 불일치', NAME_MISMATCH: '이름 불일치' };
  return group[parts[1]] + ' ' + (kind[parts[2]] ?? parts[2]);
}
function location(value: string) {
  const [file, sheet, row] = value.split(':');
  return (file === '0' ? '교육' : '지급 ' + file + '번') + ' · ' + sheet + '시트 ' + row + '행';
}
function total(totals: Totals | undefined, key: Group) {
  if (!totals) return '—';
  const { count, amount } = totals[key];
  const [whole, fraction] = (amount ?? '').split('.');
  const won = amount === null ? '금액 확인 필요' : BigInt(whole).toLocaleString('ko-KR') + (fraction ? '.' + fraction : '') + '원';
  return count.toLocaleString('ko-KR') + '건 · ' + won;
}

export default function MigrationReviewPage() {
  const { hasPermission } = useAuth();
  const [report, setReport] = useState<Report>();
  const [selected, setSelected] = useState<Row>();
  const [filter, setFilter] = useState<string>();
  const [refresh, setRefresh] = useState(0);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const sending = useRef(false);
  const [error, setError] = useState('');
  const [saveError, setSaveError] = useState('');
  const [notice, setNotice] = useState('');
  const [form] = Form.useForm<Fields>();
  const writable = hasPermission('EXCEL_IMPORT', 'EXECUTE') && selected?.decision !== 'BLOCKED';

  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setError('');
    setReport(undefined);
    apiRequest<Report>(endpoint, { signal: request.signal })
      .then(data => { if (!request.signal.aborted) setReport(data); })
      .catch(e => { if (!request.signal.aborted) setError(e instanceof ApiClientError ? e.message : '검토 목록 조회에 실패했습니다.'); })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [refresh]);

  function open(row: Row) {
    setSaveError('');
    setNotice('');
    setSelected(row);
    form.setFieldsValue({ evidence: '', organization: row.mapping.organization ?? '',
      instructors: row.mapping.instructors.join(', '), code: row.mapping.course?.[0] ?? '',
      version: row.mapping.course?.[1] ?? '' });
  }

  async function submit(decision: Event['decision']) {
    if (!selected || !report || !writable || sending.current) return;
    const values = form.getFieldsValue();
    const instructors = values.instructors.split(',').map(s => s.trim());
    const code = values.code.trim(), version = values.version.trim();
    if (!/^[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i.test(values.evidence.trim())) {
      setSaveError('증빙 ID를 UUID 형식으로 입력하세요.'); return;
    }
    if (decision === 'APPROVE' && (!values.organization.trim() || instructors.some(s => !s)
        || Boolean(code) !== Boolean(version) || (selected.locator.startsWith('0:') && !code))) {
      setSaveError('기관과 강사 ID, 과정 코드와 버전을 확인하세요.'); return;
    }
    const mapping = decision === 'REJECT' ? null : { organization: values.organization.trim(), instructors,
      course: code ? [code, version] : null };
    sending.current = true;
    setSaving(true);
    setSaveError('');
    try {
      const result = await apiRequest<Report>(endpoint, { method: 'POST', body: JSON.stringify({
        batch: report.batch, locator: selected.locator, revision: selected.revision + 1,
        evidenceId: values.evidence.trim(), decision, mapping,
      }) });
      setReport(result);
      setSelected(undefined);
      setNotice(location(selected.locator) + '의 ' + states[decision] + ' 기록을 저장했습니다.');
    } catch (e) {
      if (e instanceof ApiClientError && e.status === 409) {
        setSelected(undefined);
        setReport(undefined);
        setError('검토 상태가 변경됐거나 다른 검토가 진행 중입니다. 다시 조회하세요.');
      } else setSaveError(e instanceof ApiClientError ? e.message : '처리 결과를 다시 조회하세요.');
    } finally { sending.current = false; setSaving(false); }
  }

  const rows = report?.queue.filter(row => !filter || row.decision === filter) ?? [];
  const problems = [...(report?.blockers ?? []), ...(report?.differences ?? [])];
  return <div className="edu-panel">
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Space wrap>
        <Button loading={loading} disabled={saving} onClick={() => { setNotice(''); setRefresh(v => v + 1); }}>다시 조회</Button>
        {report && <Tag color={report.status === 'MATCHED' ? 'green' : 'orange'}>{outcomes[report.status]}</Tag>}
      </Space>
      {error && <Alert type="error" message={error} showIcon />}
      {notice && <Alert type="success" message={notice} />}
      {report && <>
        <Typography.Text copyable={{ text: report.batch }}>배치 {report.batch.slice(0, 16)}…</Typography.Text>
        {report.reviewSha256 && <Typography.Text copyable={{ text: report.reviewSha256 }}>
          검토 해시 {report.reviewSha256.slice(0, 16)}…</Typography.Text>}
        <Table<Group> size="small" rowKey={group => group} dataSource={['education', 'payments']} pagination={false}
          scroll={{ x: 760 }} columns={[
            { title: '구분', render: group => group === 'education' ? '교육 매출액' : '강사료 원본 실지급액' },
            { title: '이관 전', align: 'right', render: group => total(report.before, group) },
            { title: '이관 후', align: 'right', render: group => total(report.after, group) },
            { title: '차이', align: 'right', render: group => total(report.delta, group) },
          ]} />
        {problems.length > 0 && <Table size="small" pagination={{ pageSize: 20 }} dataSource={problems}
          rowKey={p => JSON.stringify(p)} columns={[
            { title: '원본 위치', render: (_, p) => p.locator ? location(p.locator) :
              Object.entries(p).filter(([name]) => name !== 'code').map(([name, value]) => name + ' ' + value).join(' · ') || '배치' },
            { title: '확인할 항목', render: (_, p) => reason(p.code) },
          ]} />}
        <Space><strong>검토 대상 {rows.length}건</strong>
          <Select aria-label="검토 상태" placeholder="전체 상태" allowClear style={{ width: 155 }} value={filter}
            onChange={setFilter} options={Object.entries(states).map(([value, label]) => ({ value, label }))} />
        </Space>
        <Table<Row> size="small" rowKey="locator" dataSource={rows} pagination={{ pageSize: 20 }} scroll={{ x: 680 }}
          locale={{ emptyText: '해당하는 검토 행이 없습니다.' }} columns={[
            { title: '원본 위치', render: (_, row) => location(row.locator) },
            { title: '사유', render: (_, row) => row.reasons.map(reason).join(' · ') },
            { title: '결정', render: (_, row) => states[row.decision] },
            { title: '이력', render: (_, row) => row.revision + '건' },
            { title: '상세', render: (_, row) => <Button onClick={() => open(row)}>검토</Button> },
          ]} />
      </>}
    </Space>
    <Modal open={!!selected} title={selected && location(selected.locator)} forceRender
      onCancel={() => { if (!saving) setSelected(undefined); }}
      footer={<Space><Button disabled={saving} onClick={() => setSelected(undefined)}>닫기</Button>
        {writable && <><Button danger disabled={saving} onClick={() => void submit('REJECT')}>반려</Button>
          <Button type="primary" disabled={saving} onClick={() => void submit('APPROVE')}>승인</Button></>}
      </Space>}>
      <p>{selected?.reasons.map(reason).join(' · ')}</p>
      {saveError && <Alert type="error" message={saveError} />}
      <Form form={form} layout="vertical" disabled={!writable || saving}>
        <Form.Item label="기관 ID" name="organization"><Input maxLength={100} /></Form.Item>
        <Form.Item label="강사 ID (여러 명은 쉼표로 구분)" name="instructors"><Input /></Form.Item>
        <Space wrap><Form.Item label="과정 코드" name="code"><Input maxLength={100} /></Form.Item>
          <Form.Item label="과정 버전" name="version"><Input maxLength={100} /></Form.Item></Space>
        {writable && <Form.Item label="증빙 ID (UUID)" name="evidence"><Input maxLength={36} /></Form.Item>}
      </Form>
      {selected?.history.map(event => <details key={event.revision}>
        <summary>{event.revision}차 {states[event.decision]} · {new Date(event.recordedAt).toLocaleString('ko-KR')}</summary>
        <p>검토자 {event.reviewerId}<br />증빙 {event.evidenceId}</p>
        {event.mapping && <p>기관 {event.mapping.organization} · 강사 {event.mapping.instructors.join(', ')}
          {event.mapping.course && ' · 과정 ' + event.mapping.course.join(' / ')}</p>}
      </details>)}
    </Modal>
  </div>;
}
