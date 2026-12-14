import { useEffect, useState } from 'react';
import { Alert, Button, Form, Input, Modal, Select, Switch, Tag } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CommonDataGrid, type GridColumnMeta } from '../../components/CommonDataGrid/CommonDataGrid';
import { useGridCsv } from '../../components/CommonDataGrid/useGridCsv';
import type { ApiPageResponse } from '../../types/api';
import { OrganizationDirectoryModal } from './OrganizationDirectoryModal';

interface Organization {
  id: string;
  name: string;
  active: boolean;
  version: number;
}

interface OrganizationFormValues {
  name: string;
  active: boolean;
}

const organizationEndpoint = '/api/organizations';

export function OrganizationMasterPanel() {
  const { hasPermission } = useAuth();
  const canCreate = hasPermission('ORGANIZATION', 'CREATE');
  const canUpdate = hasPermission('ORGANIZATION', 'UPDATE');
  const canReadContacts = hasPermission('ORGANIZATION', 'READ_CONTACT');
  const [directory, setDirectory] = useState<Organization>();

  const [result, setResult] = useState<ApiPageResponse<Organization>>();
  const { rememberQuery, onExportCsv } = useGridCsv(organizationEndpoint);
  const [loading, setLoading] = useState(true);
  const [listError, setListError] = useState('');
  const [keyword, setKeyword] = useState('');
  const [search, setSearch] = useState('');
  const [active, setActive] = useState('all');
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [sort, setSort] = useState('name,asc');
  const [revision, setRevision] = useState(0);

  const [editor, setEditor] = useState<{ row?: Organization; keys: Map<string, string> }>();
  const [form] = Form.useForm<OrganizationFormValues>();
  const [saveError, setSaveError] = useState('');
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    const params = new URLSearchParams({ page: String(page), size: String(pageSize), sort });
    if (search) params.set('keyword', search);
    if (active !== 'all') params.set('active', active);

    setLoading(true);
    setListError('');
    setResult(undefined);
    apiRequest<ApiPageResponse<Organization>>(
      organizationEndpoint + '?' + params,
      { signal: controller.signal },
    ).then((response) => {
      if (controller.signal.aborted) return;
      const lastPage = pageSize === 0 ? 1 : Math.max(1, Math.ceil(response.totalCount / pageSize));
      if (page > lastPage) {
        setPage(lastPage);
      } else {
        rememberQuery(params);
        setResult(response);
      }
    }).catch((error: unknown) => {
      if (!controller.signal.aborted) {
        setListError(error instanceof ApiClientError ? error.message : '기관 목록을 조회할 수 없습니다.');
      }
    }).finally(() => {
      if (!controller.signal.aborted) setLoading(false);
    });
    return () => controller.abort();
  }, [page, pageSize, sort, search, active, revision]);

  function openEditor(row?: Organization) {
    setSaveError('');
    form.setFieldsValue({ name: row?.name ?? '', active: row?.active ?? true });
    setEditor({ row, keys: new Map() });
  }

  async function save(values: OrganizationFormValues) {
    if (!editor || saving) return;
    const name = values.name.trim();
    setSaveError('');
    setSaving(true);
    try {
      if (editor.row) {
        await apiRequest<Organization>(organizationEndpoint + '/' + encodeURIComponent(editor.row.id), {
          method: 'PATCH',
          body: JSON.stringify({ name, active: values.active, version: editor.row.version }),
        });
      } else {
        const key = editor.keys.get(name) ?? crypto.randomUUID();
        editor.keys.set(name, key);
        await apiRequest<Organization>(organizationEndpoint, {
          method: 'POST',
          headers: { 'Idempotency-Key': key },
          body: JSON.stringify({ name }),
        });
      }
      setEditor(undefined);
      setRevision((current) => current + 1);
    } catch (error) {
      setSaveError(error instanceof ApiClientError ? error.message : '기관 정보를 저장할 수 없습니다.');
      if (editor.row && error instanceof ApiClientError && error.status === 409) {
        setRevision((current) => current + 1);
      }
    } finally {
      setSaving(false);
    }
  }

  const columns: GridColumnMeta<Organization>[] = [
    {
      key: 'name', title: '기관명', align: 'left', sortable: true,
      footerValue: () => `총 ${(result?.totalCount ?? 0).toLocaleString('ko-KR')}개 기관`,
    },
    {
      key: 'active', title: '상태', align: 'center', width: 140,
      renderCell: (row) => row.active ? <Tag color="green">사용중</Tag> : <Tag>사용중지</Tag>,
    },
  ];
  if (canUpdate || canReadContacts) {
    columns.push({
      key: 'actions', title: '관리', align: 'center', width: 210,
      renderCell: row => <>
        {canUpdate && <Button size="small" onClick={() => openEditor(row)}>수정</Button>}
        {canReadContacts && <Button size="small" onClick={() => setDirectory(row)}>부서·담당자</Button>}
      </>,
    });
  }

  return (
    <>
      {directory && canReadContacts && <OrganizationDirectoryModal organization={directory}
        canManage={hasPermission('ORGANIZATION', 'MANAGE_CONTACT')} onClose={() => setDirectory(undefined)} />}
      {listError && <Alert type="error" showIcon message={listError}
        action={<Button size="small" disabled={loading} onClick={() => setRevision((current) => current + 1)}>다시 시도</Button>} />}
      <CommonDataGrid
        canDownload={hasPermission('ORGANIZATION_HISTORY', 'DOWNLOAD')}
        onExportCsv={onExportCsv}
        printFilters={[search && `검색어 ${search}`, active !== 'all' && (active === 'true' ? '활성' : '비활성')]}
        menuKey="organization-history"
        historyType="master"
        columns={columns}
        rows={result?.rows ?? []}
        totalCount={result?.totalCount ?? 0}
        page={page}
        pageSize={pageSize}
        sort={sort}
        keyword={keyword}
        loading={loading}
        loadFailed={!!listError}
        onKeywordChange={setKeyword}
        onSearchSubmit={() => {
          setSearch(keyword.trim());
          setPage(1);
          setRevision((current) => current + 1);
        }}
        onPageChange={setPage}
        onPageSizeChange={(size) => { setPageSize(size); setPage(1); }}
        onSortChange={(order) => { setSort(order); setPage(1); }}
        filters={
          <Select
            aria-label="기관 상태"
            value={active}
            onChange={(value) => { setActive(value); setPage(1); }}
            options={[
              { value: 'all', label: '전체 상태' },
              { value: 'true', label: '사용중' },
              { value: 'false', label: '사용중지' },
            ]}
          />
        }
        actions={canCreate && <Button type="primary" onClick={() => openEditor()}>기관 등록</Button>}
      />
      <Modal
        title={editor?.row ? '기관 수정' : '기관 등록'}
        open={!!editor}
        forceRender
        okText="저장"
        cancelText="취소"
        onOk={() => form.submit()}
        onCancel={() => { if (!saving) setEditor(undefined); }}
        confirmLoading={saving}
      >
        {saveError && <Alert type="error" showIcon message={saveError} />}
        <Form form={form} layout="vertical" disabled={saving} onFinish={save}>
          <Form.Item
            label="기관명"
            name="name"
            rules={[{ required: true, whitespace: true, max: 200, message: '기관명을 200자 이내로 입력해 주세요.' }]}
          >
            <Input maxLength={200} />
          </Form.Item>
          {editor?.row && (
            <Form.Item label="사용중" name="active" valuePropName="checked">
              <Switch />
            </Form.Item>
          )}
        </Form>
      </Modal>
    </>
  );
}
