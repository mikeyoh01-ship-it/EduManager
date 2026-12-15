import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, Input, Modal, Select, Space } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface ReviewValues {
  taxMode: string;
  taxRuleVersion: string;
  evidenceRef: string;
  withholdingBase: string;
  incomeTax: string;
  localTax: string;
  supplyAmount?: string;
  vatAmount?: string;
  grossAmount: string;
  netExpected: string;
}
interface ReviewEditor { version: number; approvedRuleVersions: string[]; result?: ReviewValues }
interface AccountEditor { version: number; selectedId?: string; versions: { id: string; revisionNo: number }[] }
type Fields = ReviewValues & { accountVersionId: string };

const taxOptions = [
  ['PERSON_33', '개인 3.3%'], ['PERSON_88', '개인 8.8%'], ['VAT_EXTRA', 'VAT 별도'],
  ['VAT_INCLUDED', 'VAT 포함'], ['EXEMPT', '면세'],
].map(([value, label]) => ({ value, label }));
const wonPattern = /^\d{1,18}$/;
const monetaryFields = [
  ['withholdingBase', '과세대상 (원)', true, '0'],
  ['incomeTax', '소득세 (원)', true, '0'],
  ['localTax', '지방소득세 (원)', true, '0'],
  ['supplyAmount', '공급가액 (원)', false, '0'],
  ['vatAmount', 'VAT (원)', false, '0'],
  ['grossAmount', '총지급액 (원)', true, '1'],
  ['netExpected', '실지급 예정액 (원)', true, '1'],
] as const;

export function InstructorPaymentReviewModal({ paymentId, mode, onClose, onSaved, onStale }: {
  paymentId: string;
  mode: 'tax' | 'account';
  onClose: () => void;
  onSaved: () => void;
  onStale: () => void;
}) {
  const [form] = Form.useForm<Fields>();
  async function validateNetExpected() {
    const { grossAmount, incomeTax, localTax, netExpected } = form.getFieldsValue();
    if (![grossAmount, incomeTax, localTax, netExpected].every((value) => wonPattern.test(value))) return;
    const expected = BigInt(grossAmount) - BigInt(incomeTax) - BigInt(localTax);
    if (expected !== BigInt(netExpected)) {
      throw new Error(`총지급액에서 소득세와 지방소득세를 뺀 금액은 ${expected.toLocaleString('ko-KR')}원입니다.`);
    }
  }

  const [editor, setEditor] = useState<ReviewEditor | AccountEditor>();
  const [error, setError] = useState('');
  const [loadError, setLoadError] = useState('');
  const [refresh, setRefresh] = useState(0);
  const [saving, setSaving] = useState(false);
  const [stale, setStale] = useState<'changed' | 'missing'>();
  const inFlight = useRef(false);
  const endpoint = `/api/instructor-payments/${paymentId}`;
  const tax = editor && 'approvedRuleVersions' in editor ? editor : undefined;
  const account = editor && 'versions' in editor ? editor : undefined;
  const canSave = Boolean(tax?.approvedRuleVersions.length || account?.versions.length);

  useEffect(() => {
    const request = new AbortController();
    setLoadError('');
    setEditor(undefined);
    apiRequest<ReviewEditor | AccountEditor>(`${endpoint}/${mode === 'tax' ? 'review-result' : 'account-versions'}`,
      { signal: request.signal })
      .then((data) => {
        if (request.signal.aborted) return;
        form.resetFields();
        if ('versions' in data) form.setFieldsValue({ accountVersionId: data.selectedId });
        else if (data.result) form.setFieldsValue(data.result);
        setEditor(data);
        setStale(undefined);
      })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) setLoadError(cause instanceof ApiClientError ? cause.message : '지급 검토 정보를 불러오지 못했습니다.');
      });
    return () => request.abort();
  }, [endpoint, mode, form, refresh]);

  async function save(values: Fields) {
    if (inFlight.current || stale || !editor || !canSave) return;
    inFlight.current = true;
    setSaving(true);
    setError('');
    try {
      const path = mode === 'tax' ? 'review-result' : 'account-version';
      const payload = mode === 'tax' ? values : { accountVersionId: values.accountVersionId };
      await apiRequest(`${endpoint}/${path}`, {
        method: 'PATCH', body: JSON.stringify({ ...payload, version: editor.version }),
      });
      onSaved();
    } catch (cause) {
      setError(cause instanceof ApiClientError ? cause.message : '지급 검토 정보를 저장하지 못했습니다.');
      if (cause instanceof ApiClientError && (cause.code === 'INSTRUCTOR_PAYMENT_STALE' || cause.status === 404)) {
        setStale(cause.status === 404 ? 'missing' : 'changed');
        onStale();
      }
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  }

  return (
    <Modal open title={mode === 'tax' ? '세무 검토 결과 등록' : '지급계좌 버전 연결'}
      width={mode === 'tax' ? 710 : 470} okText="저장" cancelText="닫기" confirmLoading={saving}
      okButtonProps={{ disabled: !canSave || Boolean(stale) }} onOk={form.submit} onCancel={() => { if (!inFlight.current) onClose(); }}>
      {error && <Alert type="error" showIcon message={error}
        description={stale === 'changed' ? '최신 정보를 불러오면 저장하지 않은 입력이 최신 저장 내용으로 바뀝니다.' : undefined}
        action={stale === 'changed' && <Button size="small" onClick={() => {
          setError('');
          setRefresh((value) => value + 1);
        }}>최신 정보 불러오기</Button>} />}
      {loadError && <Alert type="error" showIcon message={loadError}
        action={<Button size="small" onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
      {!editor && !loadError && <div role="status">지급 검토 정보를 불러오는 중입니다...</div>}
      {tax && !tax.approvedRuleVersions.length && <Alert type="info" showIcon message="설정된 승인 세무 규칙이 없습니다." />}
      {account && !account.versions.length && <Alert type="info" showIcon message="연결 가능한 계좌 버전이 없습니다." />}
      <Form form={form} layout="vertical" onFinish={save} disabled={!canSave || saving || Boolean(stale)}>
        {mode === 'tax' ? <>
          <Space wrap align="start">
            <Form.Item name="taxMode" label="세무구분" rules={[{ required: true }]}>
              <Select style={{ width: 145 }} options={taxOptions} />
            </Form.Item>
            <Form.Item name="taxRuleVersion" label="승인 세무 규칙" rules={[{ required: true }]}>
              <Select style={{ width: 175 }} options={tax?.approvedRuleVersions.map((value) => ({ value, label: value }))} />
            </Form.Item>
            <Form.Item name="evidenceRef" label="검토 근거 식별자" rules={[{ required: true, whitespace: true }]}>
              <Input maxLength={120} />
            </Form.Item>
          </Space>
          <Space wrap align="start">
            {monetaryFields.map(([key, label, required, min]) => (
              <Form.Item key={key} name={key} label={label}
                normalize={(value) => value === '' ? undefined : value}
                dependencies={key === 'netExpected' ? ['grossAmount', 'incomeTax', 'localTax'] : required ? undefined : ['taxMode']}
                rules={[
                  required ? { required: true } : ({ getFieldValue }) => {
                    const mode = getFieldValue('taxMode');
                    return {
                      required: mode === 'VAT_EXTRA' || mode === 'VAT_INCLUDED',
                      message: key === 'supplyAmount' ? '공급가액을 입력하세요.' : 'VAT 금액을 입력하세요.',
                    };
                  },
                  { pattern: wonPattern, message: '원 단위로 숫자만 18자리까지 입력하세요.' },
                  ...(min === '1' ? [{ pattern: /[1-9]/, message: '1원 이상 입력하세요.' }] : []),
                  ...(key === 'netExpected' ? [{ validator: validateNetExpected }] : []),
                ]}>
                <Input inputMode="numeric" autoComplete="off" style={{ width: 175 }} />
              </Form.Item>
            ))}
          </Space>
        </> : <Form.Item name="accountVersionId" label="계좌 버전" rules={[{ required: true }]}>
          <Select options={account?.versions.map(({ id, revisionNo }) => ({ value: id, label: `버전 ${revisionNo}` }))} />
        </Form.Item>}
      </Form>
    </Modal>
  );
}
