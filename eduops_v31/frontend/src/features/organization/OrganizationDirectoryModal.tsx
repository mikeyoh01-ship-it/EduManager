import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, Input, Modal, Select, Space, Switch, Table, Tabs, Tag } from 'antd';
import type { TableColumnsType } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface Fields {
  name: string;
  active: boolean;
  departmentId?: string | null;
  phone?: string | null;
  email?: string | null;
}
interface Row extends Fields { id: string; version: number }
interface Directory { active: boolean; departments: Row[]; contacts: Row[] }
type Section = 'contacts' | 'departments';

export function OrganizationDirectoryModal({ organization, canManage, onClose }: {
  organization: { id: string; name: string };
  canManage: boolean;
  onClose: () => void;
}) {
  const path = '/api/organizations/' + organization.id + '/directory';
  const [data, setData] = useState<Directory>();
  const [section, setSection] = useState<Section>('contacts');
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState('all');
  const [page, setPage] = useState(1);
  const [reload, setReload] = useState(0);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [editor, setEditor] = useState<{ id: string; row?: Row }>();
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState('');
  const [stale, setStale] = useState(false);
  const pending = useRef(false);
  const contacts = section === 'contacts';
  const label = contacts ? '담당자' : '부서';
  const writable = data?.active && canManage;

  useEffect(() => {
    const controller = new AbortController();
    setData(undefined);
    setError('');
    apiRequest<Directory>(path, { signal: controller.signal, cache: 'no-store' })
      .then(result => { if (!controller.signal.aborted) setData(result); })
      .catch(cause => {
        if (!controller.signal.aborted) setError(cause instanceof ApiClientError ? cause.message : '부서와 담당자를 조회하지 못했습니다.');
      });
    return () => controller.abort();
  }, [path, reload]);

  function resetSearch() {
    setSearch('');
    setFilter('all');
    setPage(1);
  }

  function open(row?: Row) {
    setSaveError('');
    setNotice('');
    setStale(false);
    setEditor({ id: row?.id ?? crypto.randomUUID(), row });
  }

  function cancel() {
    if (pending.current) return;
    setEditor(undefined);
    if (stale) setReload(v => v + 1);
  }

  async function save(fields: Fields) {
    if (!editor || !writable || pending.current || stale) return;
    pending.current = true;
    setSaving(true);
    setSaveError('');
    try {
      const body = { name: fields.name.trim(), active: fields.active, version: editor.row?.version,
        ...(contacts ? { departmentId: fields.departmentId ?? null, phone: fields.phone?.trim() || null,
          email: fields.email?.trim() || null } : {}) };
      await apiRequest<void>(path + '/' + section + '/' + editor.id,
        { method: 'PUT', cache: 'no-store', body: JSON.stringify(body) });
      setEditor(undefined);
      resetSearch();
      setNotice(label + ' 정보를 저장했습니다.');
      setReload(v => v + 1);
    } catch (cause) {
      setStale(cause instanceof ApiClientError &&
        ['DIRECTORY_STALE', 'ORGANIZATION_INACTIVE', 'INVALID_DEPARTMENT'].includes(cause.code));
      setSaveError(cause instanceof ApiClientError ? cause.message : '저장 결과를 확인하지 못했습니다. 같은 내용으로 다시 시도하세요.');
    } finally {
      pending.current = false;
      setSaving(false);
    }
  }

  const departments = data?.departments ?? [];
  const names = new Map(departments.map(d => [d.id, d.name]));
  const keyword = search.trim().toLowerCase();
  const rows = (data?.[section] ?? []).filter(row =>
    (filter === 'all' || String(row.active) === filter) &&
    [row.name, names.get(row.departmentId ?? ''), row.phone, row.email].some(v => v?.toLowerCase().includes(keyword)));
  const columns: TableColumnsType<Row> = [{ title: label + '명', dataIndex: 'name' }];
  if (contacts) columns.push(
    { title: '소속 부서', dataIndex: 'departmentId', render: id => names.get(id) ?? '미지정' },
    { title: '업무 전화', dataIndex: 'phone' }, { title: '이메일', dataIndex: 'email' },
  );
  else columns.push({ title: '활성 담당자', key: 'count', render: (_, row) =>
    (data?.contacts.filter(c => c.active && c.departmentId === row.id).length ?? 0) + '명' });
  columns.push({ title: '상태', dataIndex: 'active', width: 90,
    render: active => <Tag color={active ? 'green' : 'default'}>{active ? '활성' : '중지'}</Tag> });
  if (writable) columns.push({ title: '관리', key: 'edit', width: 86, render: (_, row) =>
    <Button size="small" aria-label={row.name + ' 수정'} onClick={() => open(row)}>수정</Button> });

  return <Modal open title={organization.name + ' · 부서·담당자'} width={900} footer={null}
    className="edu-no-print" onCancel={() => { if (!editor) onClose(); }}>
    <Tabs activeKey={section} items={[{ key: 'contacts', label: '담당자' }, { key: 'departments', label: '부서' }]}
      onChange={value => { setSection(value as Section); resetSearch(); setNotice(''); }} />
    {error && <Alert type="error" message={error} action={<Button onClick={() => setReload(v => v + 1)}>다시 조회</Button>} />}
    {notice && <Alert type="success" message={notice} />}
    {data && !data.active && <Alert type="info" message="사용 중지된 기관은 조회만 가능합니다." />}
    <Space wrap>
      <Input allowClear aria-label={label + ' 검색'} placeholder={contacts ? '담당자명, 부서, 전화, 이메일' : '부서명'}
        value={search} onChange={event => { setSearch(event.target.value); setPage(1); }} />
      <Select aria-label={label + ' 상태'} value={filter} style={{ width: 120 }}
        options={[{ value: 'all', label: '전체 상태' }, { value: 'true', label: '활성' }, { value: 'false', label: '중지' }]}
        onChange={value => { setFilter(value); setPage(1); }} />
      {writable && <Button type="primary" onClick={() => open()}>{label} 등록</Button>}
    </Space>
    <Table<Row> rowKey="id" size="small" columns={columns} dataSource={rows} loading={!data && !error}
      scroll={{ x: contacts ? 780 : 460 }} locale={{ emptyText: error ? '조회 실패' : '조회된 항목이 없습니다.' }}
      pagination={{ current: page, pageSize: 20, showSizeChanger: false, onChange: setPage,
        showTotal: total => '전체 ' + total + '건' }} />
    {writable && editor && <Modal open title={label + (editor.row ? ' 수정' : ' 등록')} footer={null}
      className="edu-no-print" closable={!saving} maskClosable={false} onCancel={cancel}>
      {saveError && <Alert type="error" message={saveError} />}
      <Form<Fields> layout="vertical" autoComplete="off" onFinish={save} disabled={saving || stale}
        initialValues={editor.row ?? { active: true }}>
        <Form.Item name="name" label={label + '명'} rules={[{ required: true, whitespace: true, message: '이름을 입력하세요.' }]}>
          <Input maxLength={contacts ? 100 : 120} />
        </Form.Item>
        {contacts && <>
          <Form.Item name="departmentId" label="소속 부서">
            <Select allowClear showSearch optionFilterProp="label" placeholder="미지정"
              options={departments.filter(d => d.active || d.id === editor.row?.departmentId)
                .map(d => ({ value: d.id, label: d.name + (d.active ? '' : ' (중지)'), disabled: !d.active }))} />
          </Form.Item>
          <Form.Item name="phone" label="업무 전화" rules={[{ pattern: /^[0-9+(). #xX-]*$/, message: '전화번호를 확인하세요.' }]}>
            <Input maxLength={50} />
          </Form.Item>
          <Form.Item name="email" label="이메일" rules={[{ type: 'email', message: '이메일 주소를 확인하세요.' }]}>
            <Input maxLength={254} />
          </Form.Item>
        </>}
        <Form.Item name="active" label="사용 여부" valuePropName="checked"
          extra={!contacts && editor.row ? '활성 담당자가 남은 부서는 중지할 수 없습니다.' : undefined}>
          <Switch disabled={!editor.row || saving || stale} checkedChildren="활성" unCheckedChildren="중지" />
        </Form.Item>
        <Button type="primary" htmlType="submit" loading={saving}>{label} 저장</Button>
      </Form>
      {stale && <Button onClick={cancel}>닫고 다시 조회</Button>}
    </Modal>}
  </Modal>;
}
