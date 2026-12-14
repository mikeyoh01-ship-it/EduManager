import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { ExcelImportPage } from './ExcelImportPage';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));

it('loads upload history on demand and retries the selected page', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'EXCEL_IMPORT' && action === 'READ',
  });
  vi.mocked(apiRequest).mockReset().mockResolvedValueOnce({
    items: [{ id: 'event', actorName: '테스트 관리자', template: 'COURSES', outcome: 'REGISTERED',
      occurredAt: '2026-12-12T15:00:00Z', rowCount: 7, errorCount: 0 }], hasNext: true,
  }).mockRejectedValueOnce(new Error()).mockResolvedValueOnce({ items: [], hasNext: false });
  render(<ExcelImportPage />);
  expect(apiRequest).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: '업로드 이력' }));
  await waitFor(() => expect(screen.getByText('테스트 관리자')).toBeVisible(), { timeout: 5000 });
  expect(screen.getByText('등록 완료')).toBeVisible();
  fireEvent.click(screen.getByRole('button', { name: /다\s*음/ }));
  fireEvent.click(await screen.findByRole('button', { name: '다시 조회' }));
  expect(await screen.findByText('조회된 이력이 없습니다.')).toBeVisible();
  expect(apiRequest).toHaveBeenLastCalledWith('/api/admin/excel-import/history?page=2',
    expect.objectContaining({ cache: 'no-store' }));
});

it.each([
  { reason: 'expired validation', code: 'EXCEL_VALIDATION_REQUIRED', errorMessage: '같은 파일을 다시 사전 검증해 주세요.' },
  { reason: 'rolled-back registration', code: 'EXCEL_BATCH_COMMIT_FAILED', errorMessage: '일괄 등록을 취소했습니다. 파일을 검증한 뒤 다시 시도해 주세요.' },
  { reason: 'temporary connection failure', code: null, errorMessage: '일괄 등록을 완료하지 못했습니다.' },
])('recovers an Excel commit after $reason', async ({ code, errorMessage }) => {
  let validations = 0;
  const submittedIds: FormDataEntryValue[] = [];
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => (resource === 'EXCEL_IMPORT' && action === 'EXECUTE')
      || (resource === 'COURSE_RUN' && action === 'CREATE'),
  });
  vi.mocked(apiRequest).mockImplementation(async (url, options) => {
    if (url === '/api/admin/excel-import/EDUCATION/validate') {
      validations += 1;
      return { rowCount: 1, errorCount: 0, issues: [], validationId: `validation-${validations}` };
    }
    if (url === '/api/admin/excel-import/EDUCATION/commit' && options?.body instanceof FormData) {
      const id = options.body.get('validationId');
      if (id === null) throw new Error('Missing validation ID');
      submittedIds.push(id);
      if (submittedIds.length === 1) {
        if (!code) throw new Error('Connection interrupted');
        throw new ApiClientError(409, {
          code, message: errorMessage, fieldErrors: {}, requestId: 'test-commit-failure',
        });
      }
      return { registeredCount: 1 };
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<ExcelImportPage />);
  const input = screen.getByLabelText('업로드할 XLSX 파일');
  fireEvent.change(input, { target: { files: [new File(['mock workbook'], 'education.xlsx')] } });
  const validate = screen.getByRole('button', { name: '파일 검증' });
  fireEvent.click(validate);
  const commitButton = { name: '교육 1건 일괄 등록' };
  fireEvent.click(await screen.findByRole('button', commitButton));
  expect(await screen.findByText(errorMessage)).toBeVisible();

  if (code) {
    expect(screen.queryByRole('button', commitButton)).toBeNull();
    expect(screen.queryByText('데이터 1행이 사전 검증을 통과했습니다.')).toBeNull();
    fireEvent.click(validate);
  }

  fireEvent.click(await screen.findByRole('button', commitButton));
  const receipt = await screen.findByText('교육 1건을 등록했습니다.');
  expect(receipt).toBeVisible();
  expect(submittedIds).toEqual(['validation-1', code ? 'validation-2' : 'validation-1']);
  expect(validate).toBeDisabled();

  fireEvent.change(input, { target: { files: [new File(['new workbook'], 'next-education.xlsx')] } });
  expect(validate).toBeEnabled();
  expect(receipt).not.toBeInTheDocument();
});

it.each([
  { reason: 'registration permission is missing', canCreate: false,
    notice: '교육 일괄 등록에는 생성 권한이 필요합니다. 파일 검증은 할 수 있습니다.' },
  { reason: 'the server did not issue a validation ID', canCreate: true,
    notice: '등록에 필요한 검증 ID를 받지 못했습니다. 파일을 다시 검증해 주세요.' },
])('explains why a valid workbook cannot be committed when $reason', async ({ canCreate, notice }) => {
  vi.mocked(apiRequest).mockReset().mockResolvedValue({ rowCount: 1, errorCount: 0, issues: [] });
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => (resource === 'EXCEL_IMPORT' && action === 'EXECUTE')
      || (canCreate && resource === 'COURSE_RUN' && action === 'CREATE'),
  });

  render(<ExcelImportPage />);
  fireEvent.change(screen.getByLabelText('업로드할 XLSX 파일'), {
    target: { files: [new File(['mock workbook'], 'education.xlsx')] },
  });
  fireEvent.click(screen.getByRole('button', { name: '파일 검증' }));

  expect(await screen.findByText('데이터 1행이 사전 검증을 통과했습니다.')).toBeVisible();
  expect(screen.getByText(notice)).toBeVisible();
  expect(screen.queryByRole('button', { name: '교육 1건 일괄 등록' })).toBeNull();
  expect(apiRequest).toHaveBeenCalledTimes(1);
});

it.each([
  { filename: 'education.csv', size: 1, notice: 'XLSX 형식의 파일을 선택해 주세요.' },
  { filename: 'empty.xlsx', size: 0, notice: '빈 파일입니다. 내용이 있는 XLSX 파일을 선택해 주세요.' },
  { filename: 'large.xlsx', size: 5 * 1024 * 1024 + 1, notice: '파일 크기가 5MB를 초과합니다.' },
])('rejects $filename before sending a validation request', async ({ filename, size, notice }) => {
  vi.mocked(apiRequest).mockReset().mockResolvedValue({ rowCount: 1, errorCount: 0, issues: [] });
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'EXCEL_IMPORT' && action === 'EXECUTE',
  });

  render(<ExcelImportPage />);
  const input = screen.getByLabelText('업로드할 XLSX 파일');
  const validate = screen.getByRole('button', { name: '파일 검증' });
  fireEvent.change(input, { target: { files: [new File([new Uint8Array(size)], filename)] } });

  expect(screen.getByText(notice)).toBeVisible();
  expect(validate).toBeDisabled();
  expect(apiRequest).not.toHaveBeenCalled();

  fireEvent.change(input, { target: { files: [new File(['mock workbook'], 'education.XLSX')] } });
  expect(screen.queryByText(notice)).toBeNull();
  expect(validate).toBeEnabled();
  fireEvent.click(validate);
  expect(await screen.findByText('데이터 1행이 사전 검증을 통과했습니다.')).toBeVisible();
  expect(apiRequest).toHaveBeenCalledTimes(1);
});

it('lists validation issues in workbook row order and shows how many were omitted', async () => {
  vi.mocked(apiRequest).mockReset().mockResolvedValue({ rowCount: 15, errorCount: 3, issues: [
    { row: 12, field: '과정코드', message: '과정코드를 확인해 주세요.' },
    { row: 2, field: null, message: '이 파일의 다른 행과 내용이 중복됩니다.' },
  ] });
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => (resource === 'EXCEL_IMPORT' && action === 'EXECUTE')
      || (resource === 'COURSE_RUN' && action === 'CREATE'),
  });

  render(<ExcelImportPage />);
  fireEvent.change(screen.getByLabelText('업로드할 XLSX 파일'), {
    target: { files: [new File(['mock workbook'], 'education.xlsx')] },
  });
  fireEvent.click(screen.getByRole('button', { name: '파일 검증' }));

  const [, firstIssue, secondIssue] = within(await screen.findByRole('table')).getAllByRole('row');
  expect(within(firstIssue).getByText('2행')).toBeVisible();
  expect(within(firstIssue).getByText('행 전체')).toBeVisible();
  expect(within(secondIssue).getByText('12행')).toBeVisible();
  expect(within(secondIssue).getByText('과정코드')).toBeVisible();
  expect(screen.getByText('전체 오류 3건 중 2건을 표시합니다.')).toBeVisible();
  expect(screen.queryByRole('button', { name: /일괄 등록/ })).toBeNull();
});
