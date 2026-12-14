import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, Input, Modal, Select, Space, Switch, Table, Tag } from 'antd';
import type { TableColumnsType } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

type Kind = 'BOOK' | 'SUPPLIER';
interface Fields {
  name: string;
  edition?: string | null;
  isbn?: string | null;
  listPrice?: string | null;
  contact?: string | null;
  active: boolean;
}
interface Entry extends Fields { id: string; version: number }
interface Page { rows: Entry[]; totalCount: number }

export function BookCatalogPanel({ kind }: { kind: Kind }) {
  const book = kind === 'BOOK';
  const label = book ? '도서' : '공급처';
  const endpoint = '/api/book-catalog/' + kind;
  const [keyword, setKeyword] = useState('');
  const [query, setQuery] = useState('');
  const [status, setStatus] = useState('all');
  const [page, setPage] = useState(1);
  const [refresh, setRefresh] = useState(0);
  const [data, setData] = useState<Page>();
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [editor, setEditor] = useState<{ id: string; row?: Entry }>();
  const [saveError, setSaveError] = useState('');
  const [stale, setStale] = useState(false);
  const [saving, setSaving] = useState(false);
  const pending = useRef(false);

  useEffect(() => {
    const request = new AbortController();
    const params = new URLSearchParams({ page: String(page), keyword: query });
    if (status !== 'all') params.set('active', status);
    setData(undefined);
    setError('');
    apiRequest<Page>(endpoint + '?' + params, { signal: request.signal, cache: 'no-store' })
      .then(result => {
        if (request.signal.aborted) return;
        const last = Math.max(1, Math.ceil(result.totalCount / 20));
        if (page > last) setPage(last);
        else setData(result);
      })
      .catch(cause => {
        if (!request.signal.aborted) setError(cause instanceof ApiClientError ? cause.message : '기준정보를 불러오지 못했습니다.');
      });
    return () => request.abort();
  }, [endpoint, page, query, status, refresh]);

  function open(row?: Entry) {
    setNotice('');
    setStale(false);
    setSaveError('');
    setEditor({ id: row?.id ?? crypto.randomUUID(), row });
  }

  function close() {
    if (pending.current) return;
    setEditor(undefined);
    if (stale) setRefresh(value => value + 1);
  }

  async function save(values: Fields) {
    if (pending.current || !editor || stale) return;
    pending.current = true;
    setSaving(true);
    setSaveError('');
    const name = values.name.trim();
    const body = {
      name, version: editor.row?.version, active: values.active,
      ...(book ? { edition: values.edition?.trim() || null, isbn: values.isbn?.trim() || null,
        listPrice: values.listPrice?.trim() || null } : { contact: values.contact?.trim() || null }),
    };
    try {
      await apiRequest<void>(endpoint + '/' + editor.id, { method: 'PUT', body: JSON.stringify(body), cache: 'no-store' });
      setEditor(undefined);
      setNotice(label + ' 정보를 저장했습니다.');
      if (!editor.row) {
        setPage(1);
        setKeyword(name);
        setQuery(name);
        setStatus('all');
      }
      setRefresh(value => value + 1);
    } catch (cause) {
      setStale(cause instanceof ApiClientError && cause.code === 'CATALOG_STALE');
      setSaveError(cause instanceof ApiClientError ? cause.message : '저장 결과를 확인하지 못했습니다. 같은 내용으로 다시 시도하세요.');
    } finally {
      pending.current = false;
      setSaving(false);
    }
  }

  const columns: TableColumnsType<Entry> = [{ title: label + '명', dataIndex: 'name' }];
  if (book) columns.push(
    { title: '판본', dataIndex: 'edition' },
    { title: 'ISBN', dataIndex: 'isbn' },
    { title: '정가 (원)', dataIndex: 'listPrice', align: 'right',
      render: (value: string | null) => value == null ? '미입력' : BigInt(value).toLocaleString('ko-KR') },
  );
  else columns.push({ title: '업무 연락처', dataIndex: 'contact' });
  columns.push(
    { title: '상태', dataIndex: 'active', width: 90, render: active =>
      <Tag color={active ? 'green' : 'default'}>{active ? '활성' : '중지'}</Tag> },
    { title: '관리', key: 'edit', width: 100, render: (_, row) =>
      <Button size="small" aria-label={row.name + ' 수정'} onClick={() => open(row)}>수정</Button> },
  );

  return <Space direction="vertical" style={{ width: '100%' }}>
    <Space wrap>
      <Input.Search aria-label={label + ' 검색'} placeholder={book ? '도서명, 판본, ISBN' : '공급처명'}
        maxLength={200} allowClear value={keyword} onChange={event => setKeyword(event.target.value)}
        enterButton="조회" onSearch={text => { setPage(1); setQuery(text.trim()); setRefresh(value => value + 1); }} />
      <Select aria-label={label + ' 상태'} value={status} style={{ width: 120 }}
        options={[{ value: 'all', label: '전체 상태' }, { value: 'true', label: '활성' }, { value: 'false', label: '중지' }]}
        onChange={value => { setPage(1); setStatus(value); }} />
      <Button type="primary" onClick={() => open()}>{label} 등록</Button>
    </Space>
    {notice && <Alert type="success" message={notice} />}
    {error && <Alert type="error" message={error} action={<Button onClick={() => setRefresh(v => v + 1)}>다시 조회</Button>} />}
    <Table<Entry> rowKey="id" size="small" columns={columns} dataSource={data?.rows} scroll={{ x: 720 }}
      loading={!data && !error} locale={{ emptyText: error ? '목록을 확인할 수 없습니다.' : '조회된 항목이 없습니다.' }}
      pagination={{ pageSize: 20, current: page, total: data?.totalCount ?? 0, onChange: setPage,
        showSizeChanger: false, showTotal: total => '전체 ' + total + '건' }} />
    {editor && <Modal open title={label + (editor.row ? ' 수정' : ' 등록')} footer={null}
      onCancel={close} closable={!saving} maskClosable={false}>
      {saveError && <Alert type="error" message={saveError} />}
      <Form<Fields> layout="vertical" initialValues={editor.row ?? { active: true }} onFinish={save}
        disabled={saving || stale} autoComplete="off">
        <Form.Item label={label + '명'} name="name" rules={[{ required: true, whitespace: true, message: '이름을 입력하세요.' }]}>
          <Input maxLength={200} />
        </Form.Item>
        {book ? <>
          <Form.Item label="판본" name="edition"><Input maxLength={80} /></Form.Item>
          <Form.Item label="ISBN" name="isbn"><Input maxLength={32} placeholder="10자리 또는 13자리" /></Form.Item>
          <Form.Item label="정가 (원)" name="listPrice" rules={[{ pattern: /^\d{1,18}$/, message: '0 이상의 원 단위 금액을 입력하세요.' }]}>
            <Input inputMode="numeric" maxLength={18} />
          </Form.Item>
        </> : <Form.Item label="업무 연락처" name="contact"><Input maxLength={200} /></Form.Item>}
        <Form.Item name="active" label="사용 여부" valuePropName="checked" extra="중지하면 신규 주문 선택에서 제외되며 기존 주문 내역은 유지됩니다.">
          <Switch disabled={!editor.row || saving || stale} checkedChildren="활성" unCheckedChildren="중지" />
        </Form.Item>
        <Button type="primary" htmlType="submit" loading={saving}>{label} 저장</Button>
      </Form>
      {stale && <Button onClick={close}>닫고 다시 조회</Button>}
    </Modal>}
  </Space>;
}
