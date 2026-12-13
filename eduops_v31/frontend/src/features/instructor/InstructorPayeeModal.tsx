import { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Input, Modal, Popconfirm, Table, Typography } from 'antd';
import type { TableColumnsType } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { PayeeAccountModal } from './PayeeAccountModal';

interface Payee {
  id: string;
  name: string;
  type: string;
  active: boolean;
}

interface PayeeLinks {
  version: number;
  linked: Payee[];
  candidates: Payee[];
}

const typeLabels: Record<string, string> = {
  PERSON: '개인',
  SOLE_PROPRIETOR: '개인사업자',
  CORPORATION: '법인',
};

export function InstructorPayeeModal({ id, name, canUpdate, canWriteAccount, canRevealAccount, onClose, onChanged }: {
  canWriteAccount?: boolean;
  canRevealAccount?: boolean;
  id: string;
  name: string;
  canUpdate: boolean;
  onClose: () => void;
  onChanged: () => void;
}) {
  const [data, setData] = useState<PayeeLinks>();
  const [account, setAccount] = useState<{ payee: Payee; mode: 'write' | 'reveal' }>();
  const closeAccount = useCallback(() => setAccount(undefined), []);
  const [query, setQuery] = useState('');
  const [revision, setRevision] = useState(0);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [loadError, setLoadError] = useState('');
  const [saveError, setSaveError] = useState('');
  const endpoint = `/api/instructors/${id}/payees`;

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setLoadError('');
    apiRequest<PayeeLinks>(`${endpoint}?${new URLSearchParams({ keyword: query })}`, {
      signal: controller.signal, cache: 'no-store',
    }).then((response) => {
      if (!controller.signal.aborted) setData(response);
    }).catch((cause: unknown) => {
      if (controller.signal.aborted) return;
      setData(undefined);
      setLoadError(cause instanceof ApiClientError ? cause.message : '지급대상을 불러오지 못했습니다.');
    }).finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [endpoint, query, revision]);

  async function changeLink(payee: Payee, linked: boolean) {
    if (!canUpdate || !data || loading || saving) return;
    setSaving(true);
    setSaveError('');
    try {
      await apiRequest<void>(`${endpoint}/${payee.id}`, {
        method: 'PATCH', body: JSON.stringify({ version: data.version, linked }),
      });
      onChanged();
      setLoading(true);
      setRevision((value) => value + 1);
    } catch (cause) {
      setSaveError(cause instanceof ApiClientError ? cause.message : '지급대상 연결을 저장하지 못했습니다.');
      if (cause instanceof ApiClientError && cause.status === 409) {
        onChanged();
        setLoading(true);
        setRevision((value) => value + 1);
      }
    } finally {
      setSaving(false);
    }
  }

  function columns(linked: boolean): TableColumnsType<Payee> {
    const result: TableColumnsType<Payee> = [
      { title: '지급대상명', dataIndex: 'name' },
      { title: '구분', dataIndex: 'type', render: (type: string) => typeLabels[type] ?? type },
      { title: '지급대상 ID', dataIndex: 'id' },
    ];
    if (linked) result.push({ title: '상태', dataIndex: 'active', render: (active: boolean) => active ? '활성' : '중지' });
    if (linked && (canWriteAccount || canRevealAccount)) result.push({
      title: '지급계좌', key: 'account', render: (_, payee) => payee.active && <>
        {canWriteAccount && <Button size="small" disabled={loading || saving}
          onClick={() => setAccount({ payee, mode: 'write' })}>계좌 등록</Button>}
        {canRevealAccount && <Button size="small" disabled={loading || saving}
          onClick={() => setAccount({ payee, mode: 'reveal' })}>계좌 열람</Button>}
      </>,
    });
    if (canUpdate) result.push({
      title: '관리', key: 'action', render: (_, payee) => (
        <Popconfirm
          title={`${payee.name} · ${linked ? '연결 해제' : '연결'}`}
          description={linked ? '이 지급대상은 이후 강사료 요청의 후보에서 제외됩니다.' : payee.id}
          onConfirm={() => changeLink(payee, !linked)} okText="확인" cancelText="취소" disabled={loading || saving}
        >
          <Button size="small" disabled={loading || saving}>{linked ? '해제' : '연결'}</Button>
        </Popconfirm>
      ),
    });
    return result;
  }

  return (
    <Modal open title={`${name} · 지급대상`} width={900} footer={null} closable={!saving}
      onCancel={() => { if (!saving) onClose(); }}>
      {account && (account.mode === 'write' ? canWriteAccount : canRevealAccount) &&
        <PayeeAccountModal {...account} onClose={closeAccount} />}
      {saveError && <Alert type="error" showIcon message={saveError} />}
      {loadError && <Alert type="error" showIcon message={loadError}
        action={<Button size="small" onClick={() => setRevision((value) => value + 1)}>다시 시도</Button>} />}
      <Typography.Title level={5}>연결된 지급대상</Typography.Title>
      <Table rowKey="id" size="small" loading={loading} dataSource={data?.linked ?? []}
        columns={columns(true)} scroll={{ x: 700 }} pagination={false}
        locale={{ emptyText: loadError ? '연결된 지급대상을 확인할 수 없습니다.' : '연결된 지급대상이 없습니다.' }} />
      {canUpdate && <>
        <Typography.Title level={5}>연결할 지급대상 검색</Typography.Title>
        <Input.Search aria-label="지급대상 검색" placeholder="이름 2자 이상 또는 지급대상 ID"
          maxLength={200} enterButton="검색" disabled={saving}
          onSearch={(value) => {
            setSaveError('');
            setQuery(value.trim());
            setLoading(true);
            setRevision((current) => current + 1);
          }} />
        {query.length >= 2 && <Table rowKey="id" size="small" loading={loading}
          dataSource={data?.candidates ?? []} columns={columns(false)} scroll={{ x: 700 }}
          pagination={false} locale={{ emptyText: loadError ? '검색 결과를 확인할 수 없습니다.' : '연결 가능한 지급대상이 없습니다.' }} />}
        {(data?.candidates.length ?? 0) === 25 && <Typography.Text type="secondary">
          검색 결과를 최대 25개 표시합니다. 이름을 더 입력하거나 지급대상 ID로 검색하세요.
        </Typography.Text>}
      </>}
    </Modal>
  );
}
