import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, Input, Modal, Select, Space, Tag } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { CommonDataGrid, type GridColumnMeta } from '../../components/CommonDataGrid/CommonDataGrid';
import type { ApiPageResponse } from '../../types/api';

interface Product {
  id: string;
  name: string;
  active: boolean;
  version: number;
}

interface Fields { name: string; status?: 'ACTIVE' | 'INACTIVE' }

const endpoint = '/api/platform-products';

export function PlatformProductModal({ canCreate, canUpdate, onClose, onChanged }: {
  canCreate: boolean;
  canUpdate: boolean;
  onClose: () => void;
  onChanged: () => void;
}) {
  const [form] = Form.useForm<Fields>();
  const [result, setResult] = useState<ApiPageResponse<Product>>();
  const [keyword, setKeyword] = useState('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);
  const [refresh, setRefresh] = useState(0);
  const [loading, setLoading] = useState(true);
  const [listError, setListError] = useState('');
  const [saveError, setSaveError] = useState('');
  const [saving, setSaving] = useState(false);
  const [selected, setSelected] = useState<Product | 'new'>();
  const key = useRef<string | undefined>(undefined);
  const inFlight = useRef(false);

  useEffect(() => {
    const request = new AbortController();
    const params = new URLSearchParams({ page: String(page), size: String(size), keyword: search });
    setLoading(true);
    setListError('');
    setResult(undefined);
    apiRequest<ApiPageResponse<Product>>(`${endpoint}?${params}`, { signal: request.signal })
      .then((data) => { if (!request.signal.aborted) setResult(data); })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) setListError(cause instanceof ApiClientError ? cause.message : '상품 목록을 불러오지 못했습니다.');
      })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [page, size, search, refresh]);

  function edit(product?: Product | 'new') {
    setSelected(product);
    setSaveError('');
    key.current = undefined;
    form.resetFields();
    if (product && product !== 'new') form.setFieldsValue({ name: product.name, status: product.active ? 'ACTIVE' : 'INACTIVE' });
  }

  async function save(values: Fields) {
    if (!selected || inFlight.current) return;
    inFlight.current = true;
    setSaving(true);
    setSaveError('');
    try {
      if (selected === 'new') {
        key.current ??= crypto.randomUUID();
        await apiRequest(endpoint, {
          method: 'POST', headers: { 'Idempotency-Key': key.current }, body: JSON.stringify({ name: values.name }),
        });
        setPage(1);
        setKeyword('');
        setSearch('');
      } else {
        await apiRequest(`${endpoint}/${selected.id}`, {
          method: 'PATCH', body: JSON.stringify({ name: values.name, active: values.status === 'ACTIVE', version: selected.version }),
        });
      }
      edit();
      setRefresh((value) => value + 1);
      onChanged();
    } catch (cause) {
      if (cause instanceof ApiClientError && cause.code === 'PLATFORM_PRODUCT_STALE') {
        edit();
        setRefresh((value) => value + 1);
      }
      setSaveError(cause instanceof ApiClientError ? cause.message : '상품을 저장하지 못했습니다.');
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  const columns: GridColumnMeta<Product>[] = [
    { key: 'name', title: '상품명', align: 'left', width: 320 },
    { key: 'active', title: '사용 상태', align: 'center', width: 110,
      renderCell: ({ active }) => <Tag color={active ? 'green' : undefined}>{active ? '사용' : '비활성'}</Tag> },
  ];
  if (canUpdate) {
    columns.push({ key: 'actions', title: '관리', align: 'center', width: 90,
      renderCell: (row) => <Button size="small" disabled={saving} onClick={() => edit(row)}>수정</Button>,
    });
  }

  return (
    <Modal open title="플랫폼 상품 관리" width={760} footer={null}
      onCancel={() => { if (!inFlight.current) onClose(); }}>
      {listError && <Alert type="error" showIcon message={listError}
        action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
      {saveError && <Alert type="error" showIcon message={saveError} />}
      <Form form={form} layout="vertical" onFinish={save} disabled={saving}
        onValuesChange={() => { key.current = undefined; }}>
        {selected && <Space wrap align="start">
          <Form.Item name="name" label="상품명" rules={[{ required: true, whitespace: true }]}>
            <Input maxLength={200} />
          </Form.Item>
          {selected !== 'new' && <Form.Item name="status" label="사용 상태" rules={[{ required: true }]}>
            <Select style={{ width: 115 }} options={[{ value: 'ACTIVE', label: '사용' }, { value: 'INACTIVE', label: '비활성' }]} />
          </Form.Item>}
          <Form.Item label=" " colon={false}>
            <Space>
              <Button type="primary" htmlType="submit" loading={saving}>저장</Button>
              <Button onClick={() => edit()}>닫기</Button>
            </Space>
          </Form.Item>
        </Space>}
      </Form>
      <CommonDataGrid menuKey="platform-products" columns={columns} rows={result?.rows ?? []}
        totalCount={result?.totalCount ?? 0} page={page} pageSize={size} sort="name,asc"
        keyword={keyword} loading={loading} loadFailed={!!listError} onKeywordChange={setKeyword}
        onSearchSubmit={() => { setSearch(keyword.trim()); setPage(1); }}
        onPageChange={setPage} onPageSizeChange={(value) => { setSize(value); setPage(1); }}
        onSortChange={() => undefined}
        actions={canCreate && <Button type="primary" disabled={saving} onClick={() => edit('new')}>상품 등록</Button>}
      />
    </Modal>
  );
}
