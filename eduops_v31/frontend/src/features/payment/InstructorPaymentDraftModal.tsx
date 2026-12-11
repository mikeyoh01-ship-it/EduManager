import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, Input, InputNumber, Modal, Select } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface RunOption { id: string; organizationName: string; courseName: string; businessYear: number; seasonCode: string }
interface PayeeOption { id: string; name: string }
interface Fields {
  runId: string;
  payeeId: string;
  purpose: string;
  paymentKind?: string;
  note?: string;
  amounts?: { baseFee?: string; materialFee?: string; otherAmount?: string; reimbursedAmount?: string };
}

const endpoint = '/api/instructor-payments';
const amountFields = [
  ['baseFee', '기본금액 (원)'], ['materialFee', '교안비 (원)'],
  ['otherAmount', '기타비용 (원)'], ['reimbursedAmount', '실비 (원)'],
] as const;

export function InstructorPaymentDraftModal({ canReadFinance, onClose, onSaved }: {
  canReadFinance: boolean;
  onClose: () => void;
  onSaved: (year: number, season: string) => void;
}) {
  const [form] = Form.useForm<Fields>();
  const selectedRun = Form.useWatch('runId', form);
  const [runs, setRuns] = useState<RunOption[]>();
  const [payees, setPayees] = useState<PayeeOption[]>([]);
  const [loadingPayees, setLoadingPayees] = useState(false);
  const [runError, setRunError] = useState('');
  const [payeeError, setPayeeError] = useState('');
  const [runRefresh, setRunRefresh] = useState(0);
  const [payeeRefresh, setPayeeRefresh] = useState(0);
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  const key = useRef<string | undefined>(undefined);
  const inFlight = useRef(false);

  useEffect(() => {
    const request = new AbortController();
    setRunError('');
    apiRequest<RunOption[]>(`${endpoint}/options/runs`, { signal: request.signal })
      .then((data) => { if (!request.signal.aborted) setRuns(data); })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) setRunError(cause instanceof ApiClientError ? cause.message : '교육 목록을 불러오지 못했습니다.');
      });
    return () => request.abort();
  }, [runRefresh]);

  useEffect(() => {
    setPayees([]);
    setPayeeError('');
    setLoadingPayees(Boolean(selectedRun));
    if (!selectedRun) return;
    const request = new AbortController();
    apiRequest<PayeeOption[]>(`${endpoint}/options/payees?${new URLSearchParams({ runId: selectedRun })}`,
      { signal: request.signal })
      .then((data) => { if (!request.signal.aborted) setPayees(data); })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) setPayeeError(cause instanceof ApiClientError ? cause.message : '지급대상을 불러오지 못했습니다.');
      })
      .finally(() => { if (!request.signal.aborted) setLoadingPayees(false); });
    return () => request.abort();
  }, [selectedRun, payeeRefresh]);

  async function save(values: Fields) {
    const run = runs?.find(({ id }) => id === values.runId);
    if (!run || loadingPayees || !payees.some(({ id }) => id === values.payeeId) || inFlight.current) return;
    inFlight.current = true;
    setSaving(true);
    setError('');
    try {
      key.current ??= crypto.randomUUID();
      const { amounts, ...draft } = values;
      await apiRequest(endpoint, {
        method: 'POST', headers: { 'Idempotency-Key': key.current },
        body: JSON.stringify({ ...draft, ...(canReadFinance && amounts ? { amounts } : {}) }),
      });
      onSaved(run.businessYear, run.seasonCode);
    } catch (cause) {
      setError(cause instanceof ApiClientError ? cause.message : '지급 초안을 저장하지 못했습니다.');
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  return (
    <Modal open title="강사료 지급 초안 등록" width={660} okText="초안 저장" cancelText="닫기"
      confirmLoading={saving} okButtonProps={{ disabled: !runs?.length || loadingPayees || !payees.length }}
      onOk={form.submit} onCancel={() => { if (!inFlight.current) onClose(); }}>
      {error && <Alert type="error" showIcon message={error} />}
      {runError && <Alert type="error" showIcon message={runError}
        action={<Button size="small" onClick={() => setRunRefresh((value) => value + 1)}>교육 목록 다시 조회</Button>} />}
      {payeeError && <Alert type="error" showIcon message={payeeError}
        action={<Button size="small" onClick={() => setPayeeRefresh((value) => value + 1)}>지급대상 다시 조회</Button>} />}
      {runs?.length === 0 && <Alert type="info" showIcon message="지급대상이 배정된 교육이 없습니다." />}
      {selectedRun && !loadingPayees && payees.length === 0 && !payeeError &&
        <Alert type="info" showIcon message="선택한 교육에 활성 지급대상이 없습니다." />}
      <Form form={form} layout="vertical" disabled={!runs || saving} onFinish={save}
        onValuesChange={(changed) => {
          key.current = undefined;
          if ('runId' in changed) {
            setError('');
            form.setFieldValue('payeeId', undefined);
          }
        }}>
        <Form.Item name="runId" label="교육" rules={[{ required: true }]}>
          <Select showSearch optionFilterProp="label" options={runs?.map((run) => ({
            value: run.id, label: `${run.businessYear} · ${run.organizationName} · ${run.courseName}`,
          }))} />
        </Form.Item>
        <Form.Item name="payeeId" label="지급대상" rules={[{ required: true }]}>
          <Select showSearch optionFilterProp="label" loading={loadingPayees} disabled={!selectedRun || loadingPayees || !!payeeError}
            options={payees.map(({ id, name }) => ({ value: id, label: name }))} />
        </Form.Item>
        <Form.Item name="purpose" label="지급사유" rules={[{ required: true, whitespace: true }]}>
          <Input maxLength={300} />
        </Form.Item>
        <Form.Item name="paymentKind" label="지급구분"><Input maxLength={100} /></Form.Item>
        {canReadFinance && amountFields.map(([name, label]) => (
          <Form.Item key={name} name={['amounts', name]} label={label}
            rules={[{ pattern: /^\d{1,18}$/, message: '0 이상의 원 단위 금액을 입력하세요.' }]}>
            <InputNumber stringMode min="0" max="999999999999999999" precision={0} />
          </Form.Item>
        ))}
        <Form.Item name="note" label="비고"><Input.TextArea maxLength={2000} /></Form.Item>
      </Form>
    </Modal>
  );
}
