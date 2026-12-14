import { useState, type ChangeEvent } from 'react';
import { Alert, Button, Select, Space, Table } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { ExcelImportHistoryModal } from './ExcelImportHistoryModal';

const templates = [
  { value: 'EDUCATION', label: '교육현황', resource: 'COURSE_RUN', registrationLabel: '교육' },
  { value: 'BOOKS', label: '교재현황', resource: 'BOOK_ORDER', registrationLabel: '교재 주문 초안' },
  { value: 'INSTRUCTORS', label: '강사현황', resource: 'INSTRUCTOR', registrationLabel: '강사' },
  { value: 'PLATFORM', label: '플랫폼 도입현황', resource: 'PLATFORM_CONTRACT', registrationLabel: '플랫폼 계약', requiresFinance: true },
  { value: 'PAYMENTS', label: '강사료 지급현황', resource: 'INSTRUCTOR_PAYMENT', registrationLabel: '강사료 지급 초안', requiresFinance: true },
  { value: 'COURSES', label: '과정관리', resource: 'COURSE_MASTER', registrationLabel: '과정' },
];

const invalidValidationErrors = new Set([
  'EXCEL_VALIDATION_REQUIRED', 'EXCEL_REVALIDATION_FAILED', 'EXCEL_IMPORT_CONFLICT',
  'EXCEL_COURSE_COMMIT_FAILED', 'EXCEL_INSTRUCTOR_COMMIT_FAILED', 'EXCEL_BATCH_COMMIT_FAILED',
  'EXCEL_FILE_ALREADY_REGISTERED',
]);
const maxFileBytes = 5 * 1024 * 1024;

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
  const [historyOpen, setHistoryOpen] = useState(false);
  const canValidate = hasPermission('EXCEL_IMPORT', 'EXECUTE');
  const [type, setType] = useState(templates[0].value);
  const registration = templates.find((template) => template.value === type);
  const canCommit = canValidate && registration !== undefined && hasPermission(registration.resource, 'CREATE')
    && (!registration.requiresFinance || hasPermission(registration.resource, 'READ_FINANCE'));
  const [file, setFile] = useState<File>();
  const [result, setResult] = useState<Validation>();
  const [error, setError] = useState('');
  const [pending, setPending] = useState<'validate' | 'commit'>();
  const [registeredCount, setRegisteredCount] = useState<number>();
  const loading = pending !== undefined;
  const endpoint = `/api/admin/excel-import/${type}`;
  const validationId = result?.errorCount === 0 ? result.validationId : undefined;
  const issues = result?.issues.map((issue, index) => ({ ...issue, key: index })).sort((a, b) => a.row - b.row) ?? [];

  async function validate() {
    if (!file || !canValidate || loading || registeredCount !== undefined) return;
    resetResult();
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
    if (!file || !validationId || !canCommit || loading || registeredCount !== undefined) return;
    const body = new FormData();
    body.append('file', file);
    body.append('validationId', validationId);
    setError('');
    setPending('commit');
    try {
      const receipt = await apiRequest<{ registeredCount: number }>(`${endpoint}/commit`, { method: 'POST', body });
      setRegisteredCount(receipt.registeredCount);
    } catch (cause) {
      if (cause instanceof ApiClientError && invalidValidationErrors.has(cause.code)) setResult(undefined);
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

  function selectFile(event: ChangeEvent<HTMLInputElement>) {
    const input = event.currentTarget;
    const selected = input.files?.[0];
    resetResult();
    setFile(undefined);
    if (!selected) return;

    let fileError = '';
    if (!selected.name.toLowerCase().endsWith('.xlsx')) fileError = 'XLSX 형식의 파일을 선택해 주세요.';
    else if (selected.size === 0) fileError = '빈 파일입니다. 내용이 있는 XLSX 파일을 선택해 주세요.';
    else if (selected.size > maxFileBytes) fileError = '파일 크기가 5MB를 초과합니다.';

    if (fileError) {
      input.value = '';
      setError(fileError);
      return;
    }
    setFile(selected);
  }

  return <Space direction="vertical" size="middle" style={{ width: '100%' }}>
    <Space wrap>
      <Select aria-label="엑셀 양식" value={type} options={templates} disabled={loading}
        style={{ width: 175 }} onChange={(value) => { setType(value); setFile(undefined); resetResult(); }} />
      <Button href={`${endpoint}/template`}>양식 다운로드</Button>
      {hasPermission('EXCEL_IMPORT', 'READ') &&
        <Button disabled={loading} onClick={() => setHistoryOpen(true)}>업로드 이력</Button>}
      {historyOpen && <ExcelImportHistoryModal templates={templates} onClose={() => setHistoryOpen(false)} />}
      {type === 'PAYMENTS' && canCommit && <Button href={`${endpoint}/identifiers`}>지급 식별자 목록 다운로드</Button>}
    </Space>
    {canValidate && registration && !canCommit && <Alert showIcon type="info"
      message={`${registration.registrationLabel} 일괄 등록에는 생성${registration.requiresFinance ? ' 및 재무 조회' : ''} 권한이 필요합니다. 파일 검증은 할 수 있습니다.`} />}
    {type === 'PAYMENTS' && canCommit && <Alert showIcon type="info"
      message="식별자 목록에서 같은 행의 교육 개설 ID와 지급대상 ID를 복사하세요. 검증 후 지급 초안으로 등록합니다." />}
    {canValidate && <Space wrap>
      <input key={type} type="file" aria-label="업로드할 XLSX 파일" accept=".xlsx" disabled={loading}
        onChange={selectFile} />
      <Button type="primary" disabled={!file || pending === 'commit' || registeredCount !== undefined} loading={pending === 'validate'}
        onClick={() => void validate()}>파일 검증</Button>
      {registration && canCommit && result && validationId && registeredCount === undefined &&
        <Button disabled={pending === 'validate'} loading={pending === 'commit'} onClick={() => void commit()}>
          {registration.registrationLabel} {result.rowCount}건 일괄 등록
        </Button>}
    </Space>}
    {error && <Alert showIcon type="error" message={error} />}
    {registration && registeredCount !== undefined &&
      <Alert showIcon type="success" message={`${registration.registrationLabel} ${registeredCount}건을 등록했습니다.`} />}
    {result && registeredCount === undefined && <>
      <Alert showIcon type={result.errorCount ? 'warning' : 'success'}
        message={result.errorCount ? `검증한 데이터 ${result.rowCount}행 · 오류 ${result.errorCount}건`
          : `데이터 ${result.rowCount}행이 사전 검증을 통과했습니다.`}
        description={result.errorCount === 0 && canCommit && !validationId
          ? '등록에 필요한 검증 ID를 받지 못했습니다. 파일을 다시 검증해 주세요.' : undefined} />
      {issues.length > 0 && <Table size="small"
        dataSource={issues} pagination={{ pageSize: 20, showSizeChanger: false }}
        columns={[
          { title: '엑셀 행', dataIndex: 'row', width: 120, render: (row: number) => row === 1 ? '1행 (머리글)' : `${row}행` },
          { title: '열', dataIndex: 'field', width: 180, render: (field: string | null) => field ?? '행 전체' },
          { title: '오류', dataIndex: 'message' },
        ]} />}
      {result.errorCount > issues.length && <span>전체 오류 {result.errorCount}건 중 {issues.length}건을 표시합니다.</span>}
    </>}
  </Space>;
}
