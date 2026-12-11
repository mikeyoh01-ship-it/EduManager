import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, Input, InputNumber, Modal, Select, Space, Spin } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface Option { id: string; name: string }

interface ContractFields {
  organizationId: string;
  businessYear: number;
  productId?: string;
  serviceName?: string;
  startDate?: string;
  endDate?: string;
  scopeNote?: string;
  status?: string;
  reportStatus?: string;
  ownerId?: string;
  revenue?: string;
  settlementStatus?: string;
  invoiceStatus?: string;
}

interface ContractDetail extends ContractFields {
  version: number;
  organizationName: string;
  productName?: string;
  ownerName?: string;
}

interface Options { organizations: Option[]; products: Option[]; years: number[] }

const endpoint = '/api/platform-contracts';

const choices = (items: Option[], current?: Option) => (
  current && !items.some(({ id }) => id === current.id) ? [...items, current] : items
).map(({ id, name }) => ({ value: id, label: name }));

export function PlatformContractModal({ contractId, canReadFinance, initialYear, onClose, onSaved }: {
  contractId?: string;
  canReadFinance: boolean;
  initialYear: number;
  onClose: () => void;
  onSaved: (year: number, created: boolean) => void;
}) {
  const [form] = Form.useForm<ContractFields>();
  const organization = Form.useWatch('organizationId', form);
  const [options, setOptions] = useState<Options>();
  const [detail, setDetail] = useState<ContractDetail>();
  const [owners, setOwners] = useState<Option[]>([]);
  const [ownerError, setOwnerError] = useState('');
  const [loadError, setLoadError] = useState('');
  const [contractRefresh, setContractRefresh] = useState(0);
  const [ownerRefresh, setOwnerRefresh] = useState(0);
  const [saveError, setSaveError] = useState('');
  const [saving, setSaving] = useState(false);
  const [stale, setStale] = useState(false);
  const key = useRef<string | undefined>(undefined);
  const inFlight = useRef(false);

  useEffect(() => {
    const request = new AbortController();
    setLoadError('');
    setOptions(undefined);
    Promise.all([
      apiRequest<Options>(`${endpoint}/options`, { signal: request.signal }),
      contractId ? apiRequest<ContractDetail>(`${endpoint}/${contractId}`, { signal: request.signal }) : Promise.resolve(undefined),
    ]).then(([available, existing]) => {
      if (request.signal.aborted) return;
      form.setFieldsValue(existing ?? { businessYear: available.years.includes(initialYear) ? initialYear : undefined });
      setDetail(existing);
      setOptions(available);
    }).catch((cause: unknown) => {
      if (!request.signal.aborted) setLoadError(cause instanceof ApiClientError ? cause.message : '계약 정보를 불러오지 못했습니다.');
    });
    return () => request.abort();
  }, [contractId, form, initialYear, contractRefresh]);

  useEffect(() => {
    setOwners([]);
    setOwnerError('');
    if (!organization) return;
    const request = new AbortController();
    apiRequest<Option[]>(`${endpoint}/options/owners?${new URLSearchParams({ organizationId: organization })}`,
      { signal: request.signal })
      .then((data) => { if (!request.signal.aborted) setOwners(data); })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) setOwnerError(cause instanceof ApiClientError ? cause.message : '담당자를 불러오지 못했습니다.');
      });
    return () => request.abort();
  }, [organization, ownerRefresh]);

  async function save(values: ContractFields) {
    if (!options || inFlight.current || stale) return;
    const { revenue, settlementStatus, invoiceStatus, startDate, endDate, ...contract } = values;
    const fields = {
      ...contract, startDate: startDate || null, endDate: endDate || null,
      ...(canReadFinance ? { finance: { revenue: revenue ?? null, settlementStatus, invoiceStatus } } : {}),
    };
    inFlight.current = true;
    setSaveError('');
    setSaving(true);
    try {
      if (contractId && detail) {
        await apiRequest(`${endpoint}/${contractId}`, {
          method: 'PATCH', body: JSON.stringify({ version: detail.version, contract: fields }),
        });
      } else {
        key.current ??= crypto.randomUUID();
        await apiRequest(endpoint, {
          method: 'POST', headers: { 'Idempotency-Key': key.current }, body: JSON.stringify(fields),
        });
      }
      onSaved(values.businessYear, !contractId);
    } catch (cause) {
      if (cause instanceof ApiClientError && cause.code === 'PLATFORM_CONTRACT_STALE') setStale(true);
      setSaveError(cause instanceof ApiClientError ? cause.message : '플랫폼 계약을 저장하지 못했습니다.');
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  return (
    <Modal open title={contractId ? '플랫폼 계약 수정' : '플랫폼 계약 등록'} width={740}
      okText="저장" cancelText="닫기" confirmLoading={saving}
      okButtonProps={{ disabled: !options || stale }}
      onOk={() => form.submit()} onCancel={() => { if (!inFlight.current) onClose(); }}>
      {loadError && <Alert type="error" showIcon message={loadError}
        action={<Button size="small" onClick={() => setContractRefresh((value) => value + 1)}>다시 시도</Button>} />}
      {saveError && <Alert type="error" showIcon message={saveError} />}
      {ownerError && <Alert type="warning" showIcon message={ownerError}
        action={<Button size="small" disabled={saving} onClick={() => setOwnerRefresh((value) => value + 1)}>담당자 다시 조회</Button>} />}
      {!options && !loadError && <Spin />}
      <Form form={form} layout="vertical" onFinish={save} disabled={!options || saving || stale}
        onValuesChange={(changed) => {
          key.current = undefined;
          if ('organizationId' in changed) form.setFieldValue('ownerId', undefined);
        }}>
        <Space wrap align="start">
          <Form.Item name="organizationId" label="기관" rules={[{ required: true }]}>
            <Select disabled={Boolean(contractId)} style={{ width: 270 }} showSearch optionFilterProp="label"
              options={choices(options?.organizations ?? [], detail && { id: detail.organizationId, name: detail.organizationName })} />
          </Form.Item>
          <Form.Item name="businessYear" label="업무연도" rules={[{ required: true }]}>
            <Select style={{ width: 130 }} options={options?.years.map((year) => ({ value: year, label: year }))} />
          </Form.Item>
        </Space>
        <Space wrap align="start">
          <Form.Item name="productId" label="상품">
            <Select allowClear style={{ width: 270 }} showSearch optionFilterProp="label"
              options={choices(options?.products ?? [], detail?.productId ? { id: detail.productId, name: detail.productName ?? '기존 상품' } : undefined)} />
          </Form.Item>
          <Form.Item name="serviceName" label="서비스명">
            <Input maxLength={200} />
          </Form.Item>
        </Space>
        <Space wrap align="start">
          <Form.Item name="startDate" label="계약 시작일"><Input type="date" /></Form.Item>
          <Form.Item name="endDate" label="계약 종료일"><Input type="date" /></Form.Item>
          <Form.Item name="ownerId" label="담당자">
            <Select allowClear disabled={!organization} style={{ width: 190 }} showSearch optionFilterProp="label"
              options={choices(owners, detail?.ownerId ? { id: detail.ownerId, name: detail.ownerName ?? '기존 담당자' } : undefined)} />
          </Form.Item>
        </Space>
        <Form.Item name="scopeNote" label="이용 범위"><Input.TextArea maxLength={2000} rows={2} /></Form.Item>
        <Space wrap align="start">
          <Form.Item name="status" label="계약 상태"><Input maxLength={100} /></Form.Item>
          <Form.Item name="reportStatus" label="결과보고 상태"><Input maxLength={100} /></Form.Item>
        </Space>
        {canReadFinance && <Space wrap align="start">
          <Form.Item name="revenue" label="계약 매출 (원)">
            <InputNumber stringMode min="0" max="999999999999999999" precision={0} />
          </Form.Item>
          <Form.Item name="settlementStatus" label="정산 상태"><Input maxLength={100} /></Form.Item>
          <Form.Item name="invoiceStatus" label="계산서 상태"><Input maxLength={100} /></Form.Item>
        </Space>}
      </Form>
    </Modal>
  );
}
