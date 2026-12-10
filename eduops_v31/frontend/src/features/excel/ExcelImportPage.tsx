import { useState } from 'react';
import { Alert, Button, Select, Space, Table } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';

const templates = [
  { value: 'EDUCATION', label: '교육현황' },
  { value: 'BOOKS', label: '교재현황' },
  { value: 'INSTRUCTORS', label: '강사현황' },
  { value: 'PLATFORM', label: '플랫폼 도입현황' },
  { value: 'PAYMENTS', label: '강사료 지급현황' },
  { value: 'COURSES', label: '과정관리' },
];

interface Issue {
  row: number;
  field: string | null;
  message: string;
}

interface Validation {
  rowCount: number;
  errorCount: number;
  issues: Issue[];
  validationId?: string | null;
}

export function ExcelImportPage() {
  const { hasPermission } = useAuth();
  const canValidate = hasPermission('EXCEL_IMPORT', 'EXECUTE');
  const [type, setType] = useState(templates[0].value);
  const registration = type === 'COURSES' ? { resource: 'COURSE_MASTER', label: '과정' }
    : type === 'INSTRUCTORS' ? { resource: 'INSTRUCTOR', label: '강사' }
    : type === 'PLATFORM' ? { resource: 'PLATFORM_CONTRACT', label: '플랫폼 계약' }
    : type === 'EDUCATION' ? { resource: 'COURSE_RUN', label: '교육' }
    : type === 'BOOKS' ? { resource: 'BOOK_ORDER', label: '교재 주문 초안' }
    : type === 'PAYMENTS' ? { resource: 'INSTRUCTOR_PAYMENT', label: '강사료 지급 초안' } : undefined;
  const canCommit = canValidate && registration !== undefined && hasPermission(registration.resource, 'CREATE')
    && ((type !== 'PLATFORM' && type !== 'PAYMENTS') || hasPermission(registration.resource, 'READ_FINANCE'));
  const [file, setFile] = useState<File>();
  const [result, setResult] = useState<Validation>();
  const [error, setError] = useState('');
  const [pending, setPending] = useState<'validate' | 'commit'>();
  const [registeredCount, setRegisteredCount] = useState<number>();
  const loading = pending !== undefined;
  const endpoint = `/api/admin/excel-import/${type}`;

  async function validate() {
    if (!file || !canValidate || loading) return;
    resetResult();
    if (!file.name.toLowerCase().endsWith('.xlsx') || file.size === 0 || file.size > 5 * 1024 * 1024) {
      setError('5MB 이하의 XLSX 파일을 선택해 주세요.');
      return;
    }
    const body = new FormData();
    body.append('file', file);
    setPending('validate');
    try {
      setResult(await apiRequest<Validation>(`${endpoint}/validate`, { method: 'POST', body }));
    } catch (cause) {
      setError(cause instanceof ApiClientError ? cause.message : '파일을 검증하지 못했습니다.');
    } finally {
      setPending(undefined);
    }
  }

  async function commit() {
    if (!file || !result?.validationId || !canCommit || loading || registeredCount !== undefined) return;
    const body = new FormData();
    body.append('file', file);
    body.append('validationId', result.validationId);
    setError('');
    setPending('commit');
    try {
      const receipt = await apiRequest<{ registeredCount: number }>(`${endpoint}/commit`, { method: 'POST', body });
      setRegisteredCount(receipt.registeredCount);
    } catch (cause) {
      setError(cause instanceof ApiClientError ? cause.message : '일괄 등록을 완료하지 못했습니다.');
    } finally {
      setPending(undefined);
    }
  }

  function resetResult() {
    setResult(undefined);
    setError('');
    setRegisteredCount(undefined);
  }

  return <Space direction="vertical" size="middle" style={{ width: '100%' }}>
    <Space wrap>
      <Select aria-label="엑셀 양식" value={type} options={templates} disabled={loading}
        style={{ width: 175 }} onChange={(value) => { setType(value); setFile(undefined); resetResult(); }} />
      <Button href={`${endpoint}/template`}>양식 다운로드</Button>
      {type === 'PAYMENTS' && canCommit && <Button href={`${endpoint}/identifiers`}>지급 식별자 목록 다운로드</Button>}
    </Space>
    {type === 'PAYMENTS' && <Alert showIcon type="info"
      message={canCommit
        ? '식별자 목록에서 같은 행의 교육 개설 ID와 지급대상 ID를 복사하세요. 검증 후 지급 초안으로 등록합니다.'
        : '파일 검증을 할 수 있습니다. 일괄 등록에는 지급 생성 및 재무 조회 권한이 필요합니다.'} />}
    {canValidate && <Space wrap>
      <input key={type} type="file" aria-label="업로드할 XLSX 파일" accept=".xlsx" disabled={loading}
        onChange={(event) => { setFile(event.target.files?.[0]); resetResult(); }} />
      <Button type="primary" disabled={!file || pending === 'commit'} loading={pending === 'validate'}
        onClick={() => void validate()}>파일 검증</Button>
      {registration && canCommit && result?.validationId && registeredCount === undefined &&
        <Button disabled={pending === 'validate'} loading={pending === 'commit'} onClick={() => void commit()}>
          {registration.label} {result.rowCount}건 일괄 등록
        </Button>}
    </Space>}
    {error && <Alert showIcon type="error" message={error} />}
    {registration && registeredCount !== undefined &&
      <Alert showIcon type="success" message={`${registration.label} ${registeredCount}건을 등록했습니다.`} />}
    {result && registeredCount === undefined && <>
      <Alert showIcon type={result.errorCount ? 'warning' : 'success'}
        message={result.errorCount ? `검증한 데이터 ${result.rowCount}행 · 오류 ${result.errorCount}건`
          : `데이터 ${result.rowCount}행이 사전 검증을 통과했습니다.`} />
      {result.issues.length > 0 && <Table size="small" rowKey={(_, index) => String(index)}
        dataSource={result.issues} pagination={{ pageSize: 20, showSizeChanger: false }}
        columns={[
          { title: '행', dataIndex: 'row', width: 80 },
          { title: '열', dataIndex: 'field', width: 180 },
          { title: '오류', dataIndex: 'message' },
        ]} />}
      {result.errorCount > result.issues.length && <span>오류는 최대 {result.issues.length}건까지 표시합니다.</span>}
    </>}
  </Space>;
}
