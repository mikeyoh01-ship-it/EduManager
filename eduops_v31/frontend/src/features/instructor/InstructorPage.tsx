import { useEffect, useState } from 'react';
import { Alert, Button, Form, Input, Modal, Select, Space, Switch, Tag } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CommonDataGrid, type GridColumnMeta } from '../../components/CommonDataGrid/CommonDataGrid';
import { useGridCsv } from '../../components/CommonDataGrid/useGridCsv';
import type { ApiPageResponse } from '../../types/api';
import { InstructorContactModal } from './InstructorContactModal';
import { InstructorPayeeModal } from './InstructorPayeeModal';
import { InstructorScheduleModal } from './InstructorScheduleModal';

interface InstructorProfile {
  name: string;
  primarySkill?: string | null;
  region?: string | null;
  education?: string | null;
  school?: string | null;
  note?: string | null;
  skills: string[];
}

interface Instructor extends InstructorProfile {
  id: string;
  active: boolean;
  version: number;
}

interface InstructorForm extends InstructorProfile {
  active: boolean;
}

const endpoint = '/api/instructors';

export function InstructorPage() {
  const { hasPermission } = useAuth();
  const canCreate = hasPermission('INSTRUCTOR', 'CREATE');
  const canUpdate = hasPermission('INSTRUCTOR', 'UPDATE');
  const canReadContact = hasPermission('INSTRUCTOR', 'READ_CONTACT');
  const canManagePayee = hasPermission('INSTRUCTOR', 'MANAGE_PAYEE');
  const canReadSchedule = hasPermission('COURSE_RUN', 'READ');
  const [result, setResult] = useState<ApiPageResponse<Instructor>>();
  const { rememberQuery, onExportCsv } = useGridCsv(endpoint);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [keyword, setKeyword] = useState('');
  const [search, setSearch] = useState('');
  const [active, setActive] = useState('all');
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [sort, setSort] = useState('name,asc');
  const [refresh, setRefresh] = useState(0);
  const [editor, setEditor] = useState<{ row: Instructor } | { key: string }>();
  const [schedule, setSchedule] = useState<Instructor>();
  const [contact, setContact] = useState<Instructor>();
  const [payeeInstructor, setPayeeInstructor] = useState<Instructor>();
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState('');
  const [form] = Form.useForm<InstructorForm>();

  useEffect(() => {
    const controller = new AbortController();
    const params = new URLSearchParams({ page: String(page), size: String(pageSize), sort, keyword: search });
    if (active !== 'all') params.set('active', active);
    setLoading(true);
    setError('');
    apiRequest<ApiPageResponse<Instructor>>(`${endpoint}?${params}`, { signal: controller.signal })
      .then((response) => {
        if (!controller.signal.aborted) { rememberQuery(params); setResult(response); }
      })
      .catch((cause: unknown) => {
        if (controller.signal.aborted) return;
        setResult(undefined);
        setError(cause instanceof ApiClientError ? cause.message : '강사 목록을 불러오지 못했습니다.');
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [page, pageSize, sort, search, active, refresh]);

  function openEditor(row?: Instructor) {
    form.resetFields();
    form.setFieldsValue({
      name: row?.name ?? '',
      primarySkill: row?.primarySkill ?? '',
      region: row?.region ?? '',
      education: row?.education ?? '',
      school: row?.school ?? '',
      note: row?.note ?? '',
      active: row?.active ?? true,
      skills: row?.skills ?? [],
    });
    setSaveError('');
    setEditor(row ? { row } : { key: crypto.randomUUID() });
  }

  async function save({ active: activeValue, ...profile }: InstructorForm) {
    if (!editor || saving) return;
    setSaving(true);
    setSaveError('');
    try {
      if ('row' in editor) {
        await apiRequest<void>(`${endpoint}/${editor.row.id}`, {
          method: 'PATCH',
          body: JSON.stringify({ version: editor.row.version, active: activeValue, profile }),
        });
      } else {
        await apiRequest<{ id: string }>(endpoint, {
          method: 'POST',
          headers: { 'Idempotency-Key': editor.key },
          body: JSON.stringify(profile),
        });
      }
      setEditor(undefined);
      setPage(1);
      setRefresh((value) => value + 1);
    } catch (cause) {
      setSaveError(cause instanceof ApiClientError ? cause.message : '강사 정보를 저장하지 못했습니다.');
      if (cause instanceof ApiClientError && cause.status === 409) setRefresh((value) => value + 1);
    } finally {
      setSaving(false);
    }
  }

  const columns: GridColumnMeta<Instructor>[] = [
    { key: 'name', title: '강사명', align: 'left', sortable: true,
      footerValue: () => `등록 ${result?.totalCount ?? 0}명` },
    { key: 'primarySkill', title: '주강의 분야', align: 'left' },
    { key: 'skills', title: '보조 분야', align: 'left', renderCell: (row) => row.skills.join(', ') || '—' },
    { key: 'region', title: '지역', align: 'left', width: 120 },
    { key: 'education', title: '학력', align: 'left', width: 120 },
    { key: 'school', title: '학교', align: 'left' },
    { key: 'note', title: '비고', align: 'left', defaultVisible: false },
    { key: 'active', title: '상태', align: 'center', width: 100,
      renderCell: (row) => row.active ? <Tag color="green">활성</Tag> : <Tag>중지</Tag> },
  ];
  if (canUpdate || canReadSchedule || canReadContact || canManagePayee) {
    columns.push({ key: 'actions', title: '관리', align: 'center', width: 290,
      renderCell: (row) => <Space>
        {canReadSchedule && <Button size="small" onClick={() => setSchedule(row)}>배정 일정</Button>}
        {canReadContact && <Button size="small" onClick={() => setContact(row)}>연락처</Button>}
        {canManagePayee && <Button size="small" onClick={() => setPayeeInstructor(row)}>지급대상</Button>}
        {canUpdate && <Button size="small" onClick={() => openEditor(row)}>수정</Button>}
      </Space> });
  }

  const editing = editor !== undefined && 'row' in editor;
  return <>
    {error && <Alert type="error" showIcon message={error}
      action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
    <CommonDataGrid
      canDownload={hasPermission('INSTRUCTOR', 'DOWNLOAD')}
      onExportCsv={onExportCsv}
      printFilters={[search && `검색어 ${search}`, active !== 'all' && (active === 'true' ? '활성' : '비활성')]}
      menuKey="instructors" columns={columns} rows={result?.rows ?? []} totalCount={result?.totalCount ?? 0}
      page={page} pageSize={pageSize} sort={sort} keyword={keyword} loading={loading} loadFailed={!!error}
      onKeywordChange={(value) => setKeyword(value.slice(0, 200))}
      onSearchSubmit={() => { setSearch(keyword.trim()); setPage(1); setRefresh((value) => value + 1); }}
      onPageChange={setPage}
      onPageSizeChange={(size) => { setPageSize(size); setPage(1); }}
      onSortChange={(value) => { setSort(value); setPage(1); }}
      filters={<Select aria-label="강사 상태" value={active} onChange={(value) => { setActive(value); setPage(1); }}
        options={[
          { value: 'all', label: '전체 상태' },
          { value: 'true', label: '활성' },
          { value: 'false', label: '중지' },
        ]} />}
      actions={canCreate && <Button type="primary" onClick={() => openEditor()}>강사 등록</Button>}
    />
    {schedule && <InstructorScheduleModal id={schedule.id} name={schedule.name} onClose={() => setSchedule(undefined)} />}
    {contact && <InstructorContactModal id={contact.id} name={contact.name} canUpdate={canUpdate}
      onClose={() => setContact(undefined)}
      onSaved={() => { setContact(undefined); setRefresh((value) => value + 1); }} />}
    {payeeInstructor && <InstructorPayeeModal id={payeeInstructor.id} name={payeeInstructor.name}
      canWriteAccount={hasPermission('PAYEE_SECURE', 'WRITE')} canRevealAccount={hasPermission('PAYEE_SECURE', 'REVEAL')}
      canUpdate={canUpdate} onClose={() => setPayeeInstructor(undefined)}
      onChanged={() => setRefresh((value) => value + 1)} />}
    <Modal title={editing ? '강사 정보 수정' : '강사 등록'} open={!!editor} forceRender
      okText="저장" cancelText="취소" confirmLoading={saving} onOk={() => form.submit()}
      onCancel={() => { if (!saving) setEditor(undefined); }}>
      {saveError && <Alert type="error" showIcon message={saveError} />}
      <Form form={form} layout="vertical" disabled={saving} onFinish={save}>
        <Form.Item label="강사명" name="name" rules={[{ required: true, whitespace: true, max: 200 }]}>
          <Input maxLength={200} />
        </Form.Item>
        <Form.Item label="주강의 분야" name="primarySkill"><Input maxLength={200} /></Form.Item>
        <Form.Item label="보조 분야" name="skills" rules={[{
          validator: (_, values: string[] = []) =>
            values.length <= 30 && values.every((value) => value.trim() && value.length <= 200)
              ? Promise.resolve()
              : Promise.reject(new Error('보조 분야는 항목당 200자, 최대 30개까지 입력해 주세요.')),
        }]}>
          <Select mode="tags" />
        </Form.Item>
        <Form.Item label="지역" name="region"><Input maxLength={100} /></Form.Item>
        <Form.Item label="학력" name="education"><Input maxLength={100} /></Form.Item>
        <Form.Item label="학교" name="school"><Input maxLength={200} /></Form.Item>
        <Form.Item label="비고" name="note"><Input.TextArea maxLength={2000} /></Form.Item>
        {editing && <Form.Item label="활성" name="active" valuePropName="checked"><Switch /></Form.Item>}
      </Form>
    </Modal>
  </>;
}
