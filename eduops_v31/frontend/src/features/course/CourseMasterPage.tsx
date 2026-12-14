import { useEffect, useState } from 'react';
import { Alert, Button, Form, Input, InputNumber, Modal, Select, Tag } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CommonDataGrid, type GridColumnMeta } from '../../components/CommonDataGrid/CommonDataGrid';
import { useGridCsv } from '../../components/CommonDataGrid/useGridCsv';
import type { ApiPageResponse } from '../../types/api';

interface Course {
  id: string; code: string; revisionId: string; active: boolean; reviewStatus: string; version: number; revisionNo: number;
  name: string; category: string | null; defaultHours: number | null; deliveryMode: string | null;
  textbookNote: string | null; objective: string | null; curriculum: string | null;
}
interface CourseValues {
  name: string; category?: string; defaultHours?: number; deliveryMode?: string;
  textbookNote?: string; objective?: string; curriculum?: string;
}
interface CourseAliases { version: number; aliases: string[] }
const endpoint = '/api/admin/courses';

export function CourseMasterPage() {
  const { hasPermission } = useAuth();
  const canCreate = hasPermission('COURSE_MASTER', 'CREATE');
  const canUpdate = hasPermission('COURSE_MASTER', 'UPDATE');
  const canDeactivate = hasPermission('COURSE_MASTER', 'DEACTIVATE');
  const [result, setResult] = useState<ApiPageResponse<Course>>();
  const { rememberQuery, onExportCsv } = useGridCsv(endpoint);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [listError, setListError] = useState('');
  const [keyword, setKeyword] = useState('');
  const [search, setSearch] = useState('');
  const [active, setActive] = useState('true');
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [sort, setSort] = useState('name,asc');
  const [revision, setRevision] = useState(0);
  const [editor, setEditor] = useState<Course>();
  const [editorOpen, setEditorOpen] = useState(false);
  const [form] = Form.useForm<CourseValues>();
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState('');
  const [aliasEditor, setAliasEditor] = useState<Course>();
  const [aliasLoading, setAliasLoading] = useState(false);
  const [aliasSaving, setAliasSaving] = useState(false);
  const [aliasError, setAliasError] = useState('');
  const [aliasForm] = Form.useForm<CourseAliases>();

  useEffect(() => {
    const controller = new AbortController();
    const params = new URLSearchParams({ page: String(page), size: String(pageSize), sort });
    if (search) params.set('keyword', search);
    if (active !== 'all') params.set('active', active);
    setLoading(true); setError(''); setListError('');
    apiRequest<ApiPageResponse<Course>>(`${endpoint}?${params}`, { signal: controller.signal })
      .then((response) => { if (!controller.signal.aborted) { rememberQuery(params); setResult(response); } })
      .catch((cause: unknown) => {
        if (controller.signal.aborted) return;
        setResult(undefined);
        setListError(cause instanceof ApiClientError ? cause.message : '과정 목록을 불러오지 못했습니다.');
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [page, pageSize, sort, search, active, revision]);

  function openEditor(row?: Course) {
    setEditorOpen(true);
    setSaveError(''); setEditor(row);
    form.setFieldsValue({ name: row?.name ?? '', category: row?.category ?? '', defaultHours: row?.defaultHours ?? undefined,
      deliveryMode: row?.deliveryMode ?? '', textbookNote: row?.textbookNote ?? '', objective: row?.objective ?? '', curriculum: row?.curriculum ?? '' });
  }
  async function save(values: CourseValues) {
    if (saving) return;
    setSaving(true); setSaveError('');
    try {
      const body = { ...values, name: values.name.trim(), version: editor?.version };
      if (editor) {
        await apiRequest<Course>(`${endpoint}/${editor.id}/revision`, { method: 'PUT', body: JSON.stringify(body) });
      } else {
        await apiRequest<Course>(endpoint, { method: 'POST', headers: { 'Idempotency-Key': crypto.randomUUID() }, body: JSON.stringify(values) });
      }
      setEditorOpen(false); setEditor(undefined); setRevision((value) => value + 1);
    } catch (cause) {
      setSaveError(cause instanceof ApiClientError ? cause.message : '과정을 저장하지 못했습니다.');
      if (cause instanceof ApiClientError && cause.status === 409) setRevision((value) => value + 1);
    } finally { setSaving(false); }
  }
  async function deactivate(row: Course) {
    try {
      await apiRequest<Course>(`${endpoint}/${row.id}/deactivate`, { method: 'POST', body: JSON.stringify({ version: row.version }) });
      setRevision((value) => value + 1);
    } catch (cause) { setError(cause instanceof ApiClientError ? cause.message : '과정을 중지하지 못했습니다.'); }
  }
  async function openAliases(row: Course) {
    setAliasEditor(row); setAliasError(''); setAliasLoading(true);
    try {
      const current = await apiRequest<CourseAliases>(`${endpoint}/${row.id}/aliases`);
      setAliasEditor(row); aliasForm.setFieldsValue(current);
    } catch (cause) {
      setAliasEditor(undefined);
      setError(cause instanceof ApiClientError ? cause.message : '과정 별칭을 불러오지 못했습니다.');
    } finally { setAliasLoading(false); }
  }
  async function saveAliases(values: CourseAliases) {
    if (!aliasEditor || aliasSaving) return;
    setAliasSaving(true); setAliasError('');
    try {
      await apiRequest<CourseAliases>(`${endpoint}/${aliasEditor.id}/aliases`, {
        method: 'PUT', body: JSON.stringify({ version: values.version, aliases: values.aliases ?? [] }),
      });
      setAliasEditor(undefined); setRevision((value) => value + 1);
    } catch (cause) {
      setAliasError(cause instanceof ApiClientError ? cause.message : '과정 별칭을 저장하지 못했습니다.');
      if (cause instanceof ApiClientError && cause.status === 409) setRevision((value) => value + 1);
    } finally { setAliasSaving(false); }
  }

  const columns: GridColumnMeta<Course>[] = [
    { key: 'code', title: '과정코드', align: 'center', width: 130 },
    { key: 'name', title: '과정명', align: 'left', sortable: true, footerValue: () => `전체 ${result?.totalCount ?? 0}개 과정` },
    { key: 'category', title: '분류', align: 'left', width: 140 },
    { key: 'defaultHours', title: '기본시간', align: 'right', width: 110, renderCell: (row) => row.defaultHours == null ? '—' : row.defaultHours.toLocaleString('ko-KR') },
    { key: 'revisionNo', title: '개정', align: 'center', width: 90, renderCell: (row) => `v${row.revisionNo}` },
    { key: 'active', title: '상태', align: 'center', width: 110, renderCell: (row) => row.active ? <Tag color="green">사용중</Tag> : <Tag>중지</Tag> },
  ];
  if (canUpdate || canDeactivate) columns.push({ key: 'actions', title: '관리', align: 'center', width: 220,
    renderCell: (row) => <>{canUpdate && <Button size="small" onClick={() => openEditor(row)}>개정</Button>}{canUpdate && <Button size="small" onClick={() => void openAliases(row)}>별칭</Button>}{canDeactivate && row.active && <Button size="small" danger onClick={() => void deactivate(row)}>중지</Button>}</> });

  return <>
    {error && <Alert type="error" showIcon message={error} />}
    {listError && <Alert type="error" showIcon message={listError}
      action={<Button size="small" disabled={loading} onClick={() => setRevision((value) => value + 1)}>다시 시도</Button>} />}
    <CommonDataGrid menuKey="admin-courses" columns={columns} rows={result?.rows ?? []} totalCount={result?.totalCount ?? 0}
      canDownload={hasPermission('COURSE_MASTER', 'DOWNLOAD')}
      onExportCsv={onExportCsv}
      printFilters={[search && `검색어 ${search}`, active !== 'all' && (active === 'true' ? '활성' : '비활성')]}
      page={page} pageSize={pageSize} sort={sort} keyword={keyword} loading={loading} loadFailed={!!listError}
      onKeywordChange={setKeyword} onSearchSubmit={() => { setSearch(keyword.trim()); setPage(1); setRevision((value) => value + 1); }}
      onPageChange={setPage} onPageSizeChange={(size) => { setPageSize(size); setPage(1); }} onSortChange={(value) => { setSort(value); setPage(1); }}
      filters={<Select aria-label="과정 상태" value={active} onChange={(value) => { setActive(value); setPage(1); }} options={[
        { value: 'all', label: '전체 상태' }, { value: 'true', label: '사용중' }, { value: 'false', label: '중지' },
      ]} />}
      actions={canCreate && <Button type="primary" onClick={() => openEditor()}>과정 등록</Button>} />
    <Modal title={editor ? '과정 개정 등록' : '과정 등록'} open={editorOpen}
      forceRender okText="저장" cancelText="취소" onOk={() => form.submit()} onCancel={() => { if (!saving) { setEditorOpen(false); setEditor(undefined); } }} confirmLoading={saving}>
      {saveError && <Alert type="error" showIcon message={saveError} />}
      <Form form={form} layout="vertical" disabled={saving} onFinish={save}>
        <Form.Item label="과정명" name="name" rules={[{ required: true, whitespace: true, max: 200 }]}><Input maxLength={200} /></Form.Item>
        <Form.Item label="분류" name="category"><Input maxLength={100} /></Form.Item>
        <Form.Item label="기본시간" name="defaultHours"><InputNumber min={0} max={999999.99} precision={2} style={{ width: '100%' }} /></Form.Item>
        <Form.Item label="교육방식" name="deliveryMode"><Input maxLength={80} /></Form.Item>
        <Form.Item label="교재 안내" name="textbookNote"><Input maxLength={1000} /></Form.Item>
        <Form.Item label="교육목표" name="objective"><Input.TextArea maxLength={4000} rows={3} /></Form.Item>
        <Form.Item label="커리큘럼" name="curriculum"><Input.TextArea maxLength={12000} rows={5} /></Form.Item>
      </Form>
    </Modal>
    <Modal title={`과정 별칭 · ${aliasEditor?.code ?? ''}`} open={aliasEditor !== undefined}
      forceRender okText="저장" cancelText="취소" confirmLoading={aliasSaving || aliasLoading}
      onOk={() => aliasForm.submit()} onCancel={() => { if (!aliasSaving) setAliasEditor(undefined); }}>
      {aliasError && <Alert type="error" showIcon message={aliasError} />}
      <Form form={aliasForm} layout="vertical" disabled={aliasSaving || aliasLoading} onFinish={saveAliases}>
        <Form.Item name="version" hidden><InputNumber /></Form.Item>
        <Form.Item label="별칭" name="aliases" extra="별칭을 입력하고 Enter를 누르세요. 다른 과정에서 사용하는 별칭은 저장할 수 없습니다.">
          <Select mode="tags" tokenSeparators={[',', '\n']} maxTagCount="responsive" />
        </Form.Item>
      </Form>
    </Modal>
  </>;
}
