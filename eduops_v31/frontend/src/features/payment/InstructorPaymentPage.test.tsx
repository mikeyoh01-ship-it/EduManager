import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { InstructorPaymentPage } from './InstructorPaymentPage';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));
vi.mock('../../components/CommonDataGrid/CommonDataGrid', () => ({
  CommonDataGrid: ({ columns, rows, actions, filters, loadFailed, onPageChange, totals = {}, sort, onSortChange,
    keyword, onKeywordChange, onSearchSubmit, onPageSizeChange }: {
    keyword: string;
    onKeywordChange: (value: string) => void;
    onSearchSubmit: () => void;
    onPageSizeChange: (size: number) => void;
    filters: ReactNode;
    sort: string;
    onSortChange: (value: string) => void;
    columns: { key: string; title: string; sortable?: boolean; renderCell?: (row: object) => ReactNode;
      footerValue?: (totals: Record<string, unknown>) => ReactNode }[];
    totals?: Record<string, unknown>;
    rows: object[];
    actions: ReactNode;
    loadFailed?: boolean;
    onPageChange: (page: number) => void;
  }) => <>
    <input aria-label="검색어" value={keyword} onChange={event => onKeywordChange(event.target.value)} />
    <button onClick={onSearchSubmit}>조회</button>
    <button onClick={() => onPageSizeChange(30)}>30행</button>
    {filters}{actions}<button onClick={() => onPageChange(2)}>2페이지</button><table data-load-failed={loadFailed}><thead><tr>{columns.map((column) => (
    <th key={column.key}>{column.sortable
      ? <button onClick={() => onSortChange(column.key + (sort === column.key + ',asc' ? ',desc' : ',asc'))}>{column.title}</button>
      : column.title}</th>
  ))}</tr></thead><tbody>{rows.map((row) => (
    <tr key={String(Reflect.get(row, 'id'))}>{columns.map((column) => (
      <td key={column.key}>{column.renderCell?.(row)}</td>
    ))}</tr>
  ))}</tbody><tfoot><tr>{columns.map((column) => (
    <td key={column.key}>{column.footerValue?.(totals)}</td>
  ))}</tr></tfoot></table></>,
}));

afterEach(() => vi.resetAllMocks());

// Scope the retry lookup to the alert instead of computing all grid header names.
async function retryButton() {
  const alert = await screen.findByText('다시 시도');
  return within(alert.closest<HTMLElement>('[role="alert"]')!).getByRole('button', { name: '다시 시도' });
}

// The mock resolves immediately. Flush its React updates before reading the next page.
async function clickAndSettle(control: HTMLElement) {
  await act(async () => { fireEvent.click(control); });
}

function paymentCell(text: string) {
  const cell = screen.getByText(text, { selector: 'tbody td' });
  expect(cell).toHaveRole('cell');
  expect(cell).toBeVisible();
  return cell;
}

const paidRow = { id: 'p1', version: 8, status: 'PAID', payeeName: '가상 강사', purpose: '특강',
  netExpected: '117000', actualPaid: '117000' };
const transfer = { paymentId: 't1', amount: '67000', paidDate: '2026-01-01', transferRef: 'TEST-1' };

it('approves only selected reviewed payments of one period and retries the same batch', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (_, action) => ['READ', 'READ_FINANCE', 'APPROVE'].includes(action),
  });
  const first = { ...paidRow, businessYear: 2026, seasonCode: 'WINTER', status: 'REVIEWED',
    actualPaid: null, ownRequest: false, purpose: '강의 A' };
  const rows = [first, { ...first, id: 'p2', version: 9, purpose: '강의 B', netExpected: '83000' },
    { ...first, id: 'p3', purpose: '본인', ownRequest: true },
    { ...first, id: 'p4', purpose: '다른 분기', seasonCode: 'SUMMER' },
    { ...first, id: 'p5', purpose: '불일치', sourceNet: '117000.0001' }];
  const request = vi.mocked(apiRequest).mockResolvedValueOnce({ rows, totalCount: rows.length })
    .mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce({ batchNo: 3, count: 2 })
    .mockResolvedValueOnce({ rows: [{ ...first, batchNo: 3, status: 'APPROVED' }], totalCount: 1 })
    .mockResolvedValueOnce({ rows: [], totalCount: 0 });
  render(<InstructorPaymentPage />);
  await waitFor(() => expect(screen.getByText('차수 일괄 승인').closest('button')).toBeEnabled());
  fireEvent.click(screen.getByText('차수 일괄 승인'));
  expect(screen.queryByLabelText('가상 강사 본인 선택')).toBeNull();
  expect(screen.getByLabelText('가상 강사 불일치 선택')).toBeDisabled();
  fireEvent.click(screen.getByLabelText('가상 강사 강의 A 선택'));
  expect(screen.getByLabelText('가상 강사 다른 분기 선택')).toBeDisabled();
  fireEvent.click(screen.getByText(/지급대상과 금액을 확인했습니다/));
  fireEvent.click(screen.getByLabelText('가상 강사 강의 B 선택'));
  expect(screen.getByText('선택 건 승인').closest('button')).toBeDisabled();
  await waitFor(() => expect(screen.getByText(/2건 · 실지급 예정액 합계 200,000원/)).toBeVisible(), { timeout: 5000 });
  fireEvent.click(screen.getByText(/지급대상과 금액을 확인했습니다/));
  fireEvent.click(screen.getByText('선택 건 승인'));
  fireEvent.click(await screen.findByText('같은 요청으로 재시도'));
  await screen.findByText(/3차 · 2건 승인 완료/);
  await screen.findByText('3차');
  expect(request.mock.calls[1][0]).toBe('/api/instructor-payments/batches/approve');
  expect(request.mock.calls[1][1]?.headers).toEqual(request.mock.calls[2][1]?.headers);
  expect(JSON.parse(String(request.mock.calls[1][1]?.body))).toEqual({
    businessYear: 2026, seasonCode: 'WINTER', items: [{ id: 'p1', version: 8 }, { id: 'p2', version: 9 }],
  });
  fireEvent.change(screen.getByLabelText('지급 차수'), { target: { value: '3' } });
  await waitFor(() => expect(request.mock.calls[4][0]).toContain('batchNo=3'));
});

it('reuses a filing key only for retries with unchanged evidence', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (_, action) => action === 'READ_FINANCE' || action === 'RECORD_TAX',
  });
  const request = vi.mocked(apiRequest).mockResolvedValueOnce({ rows: [paidRow], totalCount: 1 })
    .mockResolvedValueOnce({ version: 8, status: 'PENDING', incomeTax: '2000', localTax: '1000' })
    .mockRejectedValueOnce(new Error()).mockRejectedValueOnce(new Error()).mockRejectedValueOnce(new Error());
  render(<InstructorPaymentPage />);
  fireEvent.click(await screen.findByText('신고·납부'));
  fireEvent.change(await screen.findByLabelText('귀속월'), { target: { value: '2026-01' } });
  const date = screen.getByLabelText('신고일');
  fireEvent.change(date, { target: { value: '2026-02-02' } });
  const confirm = screen.getByText('신고 증빙과 세액을 확인했습니다.');
  const save = screen.getByRole('button', { name: '신고 기록 저장' });
  fireEvent.click(confirm);
  for (let attempt = 0; attempt < 3; attempt++) {
    if (attempt === 2) {
      fireEvent.change(date, { target: { value: '2026-02-03' } });
      expect(save).toBeDisabled();
      fireEvent.click(confirm);
    }
    fireEvent.click(save);
    await screen.findByText('다시 조회');
  }
  const keys = request.mock.calls.slice(2).map(([, options]) => new Headers(options?.headers).get('Idempotency-Key'));
  expect(keys).toHaveLength(3);
  expect(keys[0]).toBeTruthy();
  expect(keys[1]).toBe(keys[0]);
  expect(keys[2]).not.toBe(keys[0]);
});

it('records tax remittance in two evidenced steps using the server amounts', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (_, action) => action === 'READ_FINANCE' || action === 'RECORD_TAX',
  });
  const pending = { version: 8, status: 'PENDING', incomeTax: '2000', localTax: '1000' };
  const filed = { ...pending, status: 'FILED', taxMonth: '2026-01', filedDate: '2026-02-02' };
  const request = vi.mocked(apiRequest).mockResolvedValueOnce({ rows: [{ ...paidRow, paidDate: '2026-01-31' }], totalCount: 1 })
    .mockResolvedValueOnce(pending).mockResolvedValueOnce({ status: 'FILED' }).mockResolvedValueOnce(filed)
    .mockResolvedValueOnce({ status: 'PAID' }).mockResolvedValueOnce({ ...filed, status: 'PAID', paidDate: '2026-02-03' });
  render(<InstructorPaymentPage />);
  fireEvent.click(await screen.findByText('신고·납부'));
  fireEvent.change(await screen.findByLabelText('귀속월'), { target: { value: '2026-01' } });
  fireEvent.change(screen.getByLabelText('신고일'), { target: { value: '2026-02-02' } });
  const file = screen.getByRole('button', { name: '신고 기록 저장' });
  expect(file).toBeDisabled();
  fireEvent.click(screen.getByText('신고 증빙과 세액을 확인했습니다.'));
  fireEvent.click(file);
  fireEvent.change(await screen.findByLabelText('납부일', {}, { timeout: 10000 }), { target: { value: '2026-02-01' } });
  fireEvent.click(screen.getByText('납부 증빙과 세액을 확인했습니다.'));
  const pay = screen.getByRole('button', { name: '납부 기록 저장' });
  expect(pay).toBeDisabled();
  fireEvent.change(screen.getByLabelText('납부일'), { target: { value: '2026-02-03' } });
  expect(pay).toBeDisabled();
  fireEvent.click(screen.getByText('납부 증빙과 세액을 확인했습니다.'));
  fireEvent.click(pay);
  expect(await screen.findByText('납부 완료', {}, { timeout: 10000 })).toBeInTheDocument();
  for (const [index, step, date] of [[2, 'FILE', '2026-02-02'], [4, 'PAY', '2026-02-03']] as const) {
    expect(request.mock.calls[index][0]).toBe('/api/instructor-payments/p1/tax-remittance');
    expect(JSON.parse(String(request.mock.calls[index][1]?.body))).toEqual({
      step, date, version: 8, taxMonth: '2026-01', evidenceChecked: true,
    });
  }
  expect(request.mock.calls[2][1]?.headers).not.toEqual(request.mock.calls[4][1]?.headers);
});

it.each(['PENDING', 'REVIEW_REQUIRED'])('keeps tax remittance read-only for %s', async status => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (_, action) => action === 'READ_FINANCE' || (status === 'REVIEW_REQUIRED' && action === 'RECORD_TAX'),
  });
  vi.mocked(apiRequest).mockResolvedValueOnce({ rows: [paidRow], totalCount: 1 })
    .mockResolvedValueOnce({ version: 8, status, incomeTax: '2000', localTax: '1000' });
  render(<InstructorPaymentPage />);
  fireEvent.click(await screen.findByText('신고·납부'));
  expect(await screen.findByText('소득세 (원)')).toBeInTheDocument();
  expect(screen.queryByText('신고 기록 저장')).toBeNull();
  expect(screen.queryByText('납부 기록 저장')).toBeNull();
});

it('shows transfer history and replacement references without reversal controls for finance readers', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({ hasPermission: (_, action) => action === 'READ_FINANCE' });
  const request = vi.mocked(apiRequest).mockResolvedValueOnce({ rows: [paidRow], totalCount: 1 })
    .mockResolvedValueOnce([transfer, { ...transfer, paymentId: 't0', transferRef: 'TEST-0',
      reversedDate: '2026-01-01', reason: 'ENTRY_ERROR', replacementRef: 'TEST-1' }]);
  render(<InstructorPaymentPage />);
  fireEvent.click(await screen.findByText('이체 이력'));
  expect(await screen.findByText(/정정 → TEST-1/)).toBeInTheDocument();
  expect(request.mock.calls[1][0]).toBe('/api/instructor-payments/p1/transfers');
  expect(screen.queryByText('이체 정정')).toBeNull();
  expect(screen.queryByText('이체 기록 취소')).toBeNull();
});

it.each([false, true])('saves an evidenced transfer reversal with correction=%s and refreshes', async correct => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (_, action) => ['READ_FINANCE', 'REVERSE'].includes(action) || (correct && action === 'CONFIRM_TRANSFER'),
  });
  const request = vi.mocked(apiRequest).mockResolvedValueOnce({ rows: [paidRow], totalCount: 1 })
    .mockResolvedValueOnce([transfer]).mockResolvedValueOnce({ status: 'PARTIAL' })
    .mockResolvedValueOnce({ rows: [{ ...paidRow, status: 'PARTIAL', actualPaid: correct ? '110000' : '50000' }], totalCount: 1 });
  render(<InstructorPaymentPage />);
  fireEvent.click(await screen.findByText('이체 이력'));
  fireEvent.click(await screen.findByText(correct ? '이체 정정' : '이체 기록 취소'));
  fireEvent.change(screen.getByLabelText('처리 사유'), { target: { value: 'ENTRY_ERROR' } });
  const save = screen.getByRole('button', { name: correct ? '정정 기록 저장' : '취소 기록 저장' });
  expect(save).toBeDisabled();
  if (correct) {
    fireEvent.change(screen.getByLabelText('정정 이체액 (원)'), { target: { value: '67001' } });
    fireEvent.change(screen.getByLabelText('정정 이체일'), { target: { value: '2026-01-01' } });
    fireEvent.change(screen.getByLabelText('새 이체 참조번호'), { target: { value: 'FIX-1' } });
    fireEvent.click(screen.getByText(/취소·정정 증빙/));
    expect(save).toBeDisabled();
    fireEvent.change(screen.getByLabelText('정정 이체액 (원)'), { target: { value: '60000' } });
    expect(save).toBeDisabled();
  }
  fireEvent.click(screen.getByText(/취소·정정 증빙/));
  expect(save).toBeEnabled();
  fireEvent.click(save);
  expect(await screen.findByText('부분 지급', {}, { timeout: 10000 })).toBeInTheDocument();
  expect(request.mock.calls[2][0]).toBe('/api/instructor-payments/p1/reverse-transfer');
  expect(request.mock.calls[2][1]).toMatchObject({ method: 'POST', headers: { 'Idempotency-Key': expect.any(String) } });
  expect(JSON.parse(String(request.mock.calls[2][1]?.body))).toEqual({
    version: 8, paymentId: 't1', reason: 'ENTRY_ERROR', evidenceChecked: true,
    ...(correct ? { replacement: { amount: '60000', paidDate: '2026-01-01', transferRef: 'FIX-1' } } : {}),
  });
});

it.each([
  ['READ_FINANCE', undefined],
  ['CONFIRM_TRANSFER', undefined],
  ['both', 'org-1'],
] as const)('hides transfer confirmation with permissions %s and organization %s', async (permission, organizationId) => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (_, action) => permission === 'both' || action === permission,
  });
  vi.mocked(apiRequest).mockResolvedValue({ rows: [{ id: 'p1', status: 'APPROVED', actualPaid: null }], totalCount: 1 });
  render(<InstructorPaymentPage organizationId={organizationId} />);
  expect(await screen.findByRole('cell', { name: '승인' })).toBeVisible();
  expect(screen.queryByRole('button', { name: '이체 확인' })).toBeNull();
});

it('records an explicit partial transfer and then confirms only the remaining balance', { timeout: 60000 }, async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (_, action) => action === 'READ_FINANCE' || action === 'CONFIRM_TRANSFER',
  });
  const row = { id: 'p1', version: 6, status: 'APPROVED', payeeName: '가상 강사', purpose: '특강',
    netExpected: '117000', actualPaid: null };
  const request = vi.mocked(apiRequest).mockResolvedValueOnce({ rows: [row], totalCount: 1 })
    .mockResolvedValueOnce({ status: 'PARTIAL', version: 7 })
    .mockResolvedValueOnce({ rows: [{ ...row, version: 7, status: 'PARTIAL', actualPaid: '50000' }], totalCount: 1 })
    .mockResolvedValueOnce({ status: 'PAID', version: 8 })
    .mockResolvedValueOnce({ rows: [{ ...row, version: 8, status: 'PAID', actualPaid: '117000' }], totalCount: 1 });
  render(<InstructorPaymentPage />);
  function enterTransfer(amount: string, ref: string) {
    fireEvent.change(screen.getByLabelText('실제 이체액 (원)'), { target: { value: amount } });
    fireEvent.change(screen.getByLabelText('이체일'), { target: { value: '2026-01-01' } });
    fireEvent.change(screen.getByLabelText('이체 참조번호'), { target: { value: ref } });
    fireEvent.click(screen.getByRole('checkbox', { name: /이체 증빙/ }));
  }
  fireEvent.click(await screen.findByRole('button', { name: '이체 확인' }));
  fireEvent.click(screen.getByRole('checkbox', { name: '부분 지급' }));
  enterTransfer('50000', 'TEST-1');
  await waitFor(() => expect(screen.getByText('이체 후 잔액 67,000원')).toBeVisible(), { timeout: 5000 });
  fireEvent.click(screen.getByRole('button', { name: '부분 지급 기록' }));
  fireEvent.click(await screen.findByText('추가 이체 확인', {}, { timeout: 10000 }));
  expect(JSON.parse(String(request.mock.calls[1][1]?.body))).toMatchObject({ version: 6, partial: true, amount: '50000' });
  enterTransfer('67001', 'TEST-2');
  const save = screen.getByRole('button', { name: '지급 완료 기록' });
  expect(save).toBeDisabled();
  enterTransfer('67000', 'TEST-2');
  fireEvent.click(save);
  expect(await screen.findByText('지급 완료')).toBeVisible();
  expect(JSON.parse(String(request.mock.calls[3][1]?.body))).toMatchObject({ version: 7, amount: '67000' });
});

it('confirms only an approved full transfer after checking evidence and refreshes the list', { timeout: 60000 }, async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (_, action) => action === 'READ_FINANCE' || action === 'CONFIRM_TRANSFER',
  });
  const row = { id: 'p1', version: 6, status: 'APPROVED', payeeName: '가상 강사', purpose: '특강',
    netExpected: '9007199254740993', actualPaid: null };
  const request = vi.mocked(apiRequest).mockResolvedValueOnce({ rows: [row, { ...row, id: 'p2', status: 'PARTIAL' }], totalCount: 2 })
    .mockResolvedValueOnce({ status: 'PAID', version: 7 })
    .mockResolvedValueOnce({ rows: [{ ...row, status: 'PAID', actualPaid: row.netExpected }], totalCount: 1 });
  render(<InstructorPaymentPage />);
  fireEvent.click(await screen.findByRole('button', { name: '이체 확인' }));
  const save = screen.getByRole('button', { name: '지급 완료 기록' });
  const amount = screen.getByLabelText('실제 이체액 (원)');
  expect(amount).toHaveValue('');
  fireEvent.change(amount, { target: { value: '9007199254740992' } });
  fireEvent.change(screen.getByLabelText('이체일'), { target: { value: '2026-01-01' } });
  fireEvent.change(screen.getByLabelText('이체 참조번호'), { target: { value: 'TEST-100' } });
  expect(save).toBeDisabled();
  fireEvent.change(amount, { target: { value: row.netExpected } });
  expect(save).toBeDisabled();
  fireEvent.click(screen.getByRole('checkbox', { name: /이체 증빙/ }));
  fireEvent.change(screen.getByLabelText('이체 참조번호'), { target: { value: 'TEST-101' } });
  expect(save).toBeDisabled();
  fireEvent.click(screen.getByRole('checkbox', { name: /이체 증빙/ }));
  fireEvent.click(save);
  expect(await screen.findByText('지급 완료')).toBeVisible();
  expect(request.mock.calls[1][0]).toBe('/api/instructor-payments/p1/confirm-transfer');
  expect(request.mock.calls[1][1]).toMatchObject({ method: 'POST', headers: { 'Idempotency-Key': expect.any(String) } });
  expect(JSON.parse(String(request.mock.calls[1][1]?.body))).toEqual({
    version: 6, amount: row.netExpected, paidDate: '2026-01-01', transferRef: 'TEST-101', evidenceChecked: true,
  });
  expect(screen.queryByRole('button', { name: '이체 확인' })).toBeNull();
});

it('clears the applied payment keyword on page two without losing the other filters', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({ hasPermission: (_, action) => action === 'READ_FINANCE' });
  const request = vi.mocked(apiRequest).mockResolvedValue({
    rows: [{ id: 'a', status: 'DRAFT' }], totalCount: 45,
  });
  render(<InstructorPaymentPage organizationId="fixture-organization" />);
  await screen.findByText('초안');
  fireEvent.click(screen.getByRole('checkbox', { name: '금액 불일치만' }));
  const input = screen.getByRole('textbox', { name: '검색어' });
  fireEvent.change(input, { target: { value: ' test ' } });
  fireEvent.click(screen.getByText('조회', { selector: 'button' }));
  fireEvent.click(screen.getByText('2페이지', { selector: 'button' }));
  fireEvent.change(input, { target: { value: 'new' } });
  fireEvent.change(input, { target: { value: '' } });
  await screen.findByText('초안');
  const first = '/api/instructor-payments?page=1&size=20&keyword=&organizationId=fixture-organization';
  const filtered = first + '&mismatchOnly=true';
  const searched = filtered.replace('keyword=', 'keyword=test');
  expect(request.mock.calls.map(([url]) => url)).toEqual([
    first, filtered, searched, searched.replace('page=1', 'page=2'), filtered,
  ]);
});

it('reloads the same payment search once on explicit submit and shows the updated result', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({ hasPermission: () => false });
  const draft = { rows: [{ id: 'a', status: 'DRAFT' }], totalCount: 1 };
  const request = vi.mocked(apiRequest).mockResolvedValueOnce(draft).mockResolvedValueOnce(draft)
    .mockResolvedValueOnce({ rows: [{ id: 'a', status: 'APPROVED' }], totalCount: 1 });
  render(<InstructorPaymentPage />);
  await screen.findByText('초안');
  fireEvent.change(screen.getByRole('textbox', { name: '검색어' }), { target: { value: 'test' } });
  const submit = screen.getByText('조회', { selector: 'button' });
  fireEvent.click(submit);
  await screen.findByText('초안');
  fireEvent.click(submit);
  expect(request).toHaveBeenCalledTimes(3);
  expect(request.mock.calls[2][0]).toBe(request.mock.calls[1][0]);
  expect(await screen.findByText('승인')).toBeVisible();
});

it('resets payment filters and search in one request while retaining organization, sort and page size', {
  timeout: 60000,
}, async () => {
  vi.mocked(useAuth, { partial: true, deep: true }).mockReturnValue({
    user: { businessYear: 2026, seasonCode: 'WINTER' }, hasPermission: (_, action) => action === 'READ_FINANCE',
  });
  const request = vi.mocked(apiRequest).mockResolvedValue({
    rows: [{ id: 'a', status: 'DRAFT' }], totalCount: 65, missingCounts: { actualPaid: 3 },
  });
  render(<InstructorPaymentPage organizationId="fixture-organization" />);
  await screen.findByText('초안');
  const input = screen.getByRole('textbox', { name: '검색어' });
  fireEvent.change(input, { target: { value: 'test' } });
  fireEvent.click(screen.getByText('조회', { selector: 'button' }));
  for (const [name, option] of [['분기', '하계'], ['지급 상태', '승인'], ['세무구분', '면세']]) {
    fireEvent.mouseDown(screen.getByRole('combobox', { name }));
    fireEvent.click(await screen.findByText(option));
  }
  fireEvent.click(screen.getByRole('checkbox', { name: '금액 불일치만' }));
  await clickAndSettle(await screen.findByRole('button', { name: '실제 지급액 미확인 3건 보기' }));
  for (const name of ['30행', '기관', '2페이지']) {
    await clickAndSettle(screen.getByText(name, { selector: 'button' }));
  }
  const org = '&organizationId=fixture-organization';
  const sort = '&sort=organizationName%2Casc';
  expect(request.mock.calls.at(-1)?.[0]).toBe('/api/instructor-payments?page=2&size=30&keyword=test&year=2026&season=SUMMER'
    + org + '&status=APPROVED&taxMode=EXEMPT&mismatchOnly=true&missingAmount=actualPaid' + sort);
  fireEvent.change(input, { target: { value: '미제출' } });
  const before = request.mock.calls.length;
  await clickAndSettle(screen.getByRole('button', { name: '조회 조건 초기화' }));
  expect(paymentCell('초안')).toHaveAccessibleName('초안');
  expect(request.mock.calls.slice(before).map(([url]) => url)).toEqual([
    '/api/instructor-payments?page=1&size=30&keyword=&year=2026&season=WINTER' + org + sort,
  ]);
  expect(input).toHaveValue('');
  expect(screen.getByRole('checkbox', { name: '금액 불일치만' })).not.toBeChecked();
  expect(screen.queryByRole('button', { name: '실제 지급액 미확인 필터 해제' })).not.toBeInTheDocument();
});

it('applies the mismatch filter to the whole organization list and keeps it on retry', async () => {
  vi.mocked(useAuth, { partial: true, deep: true }).mockReturnValue({
    user: { businessYear: 2026, seasonCode: 'WINTER' },
    hasPermission: (_, action) => action === 'READ_FINANCE',
  });
  const all = { rows: [{ id: 'a', status: 'DRAFT' }], totalCount: 25 };
  const request = vi.mocked(apiRequest).mockResolvedValueOnce(all).mockResolvedValueOnce(all)
    .mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce({ rows: [{ id: 'b', status: 'PAID', netExpected: '20', actualPaid: '0' }], totalCount: 1 })
    .mockResolvedValueOnce(all);
  render(<InstructorPaymentPage organizationId="fixture-organization" />);
  await screen.findByText('초안');
  fireEvent.click(screen.getByText('2페이지', { selector: 'button' }));
  await screen.findByText('초안');
  const filter = screen.getByRole('checkbox', { name: '금액 불일치만' });
  fireEvent.click(filter);
  fireEvent.click(await retryButton());
  expect(await screen.findByText('예정 대비 -20원')).toBeVisible();
  expect(filter).toBeChecked();
  fireEvent.click(filter);
  await screen.findByText('초안');
  const first = '/api/instructor-payments?page=1&size=20&keyword=&year=2026&season=WINTER&organizationId=fixture-organization';
  const filtered = first + '&mismatchOnly=true';
  expect(request.mock.calls.map(([url]) => url)).toEqual([first, first.replace('page=1', 'page=2'), filtered, filtered, first]);
});

it('filters organization payments by tax mode while preserving status across retries and reset', async () => {
  vi.mocked(useAuth, { partial: true, deep: true }).mockReturnValue({
    user: { businessYear: 2026, seasonCode: 'WINTER' }, hasPermission: () => false,
  });
  const all = { rows: [{ id: 'a', status: 'DRAFT' }], totalCount: 25 };
  const request = vi.mocked(apiRequest).mockResolvedValueOnce({ rows: [{ id: 'c', status: 'PAID' }], totalCount: 26 })
    .mockResolvedValueOnce(all).mockResolvedValueOnce(all).mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce({ rows: [{ id: 'b', status: 'DRAFT', taxMode: 'VAT_INCLUDED' }], totalCount: 1 })
    .mockResolvedValueOnce(all);
  render(<InstructorPaymentPage organizationId="fixture-organization" />);
  await screen.findByRole('cell', { name: '지급 완료' });
  fireEvent.mouseDown(screen.getByRole('combobox', { name: '지급 상태' }));
  await clickAndSettle(await screen.findByText('초안'));
  paymentCell('초안');
  await clickAndSettle(screen.getByText('2페이지', { selector: 'button' }));
  paymentCell('초안');
  const select = screen.getByRole('combobox', { name: '세무구분' });
  fireEvent.mouseDown(select);
  await clickAndSettle(await screen.findByText('VAT 포함'));
  await clickAndSettle(await retryButton());
  paymentCell('VAT 포함');
  fireEvent.mouseDown(select);
  await clickAndSettle(await screen.findByText('전체 세무구분'));
  paymentCell('초안');
  const first = '/api/instructor-payments?page=1&size=20&keyword=&year=2026&season=WINTER&organizationId=fixture-organization';
  const draft = first + '&status=DRAFT';
  const filtered = draft + '&taxMode=VAT_INCLUDED';
  expect(request.mock.calls.map(([url]) => url)).toEqual([first, draft, draft.replace('page=1', 'page=2'), filtered, filtered, draft]);
});

it('filters organization payments by status from page one, retries and restores all statuses', async () => {
  vi.mocked(useAuth, { partial: true, deep: true }).mockReturnValue({
    user: { businessYear: 2026, seasonCode: 'WINTER' }, hasPermission: () => false,
  });
  const all = { rows: [{ id: 'a', status: 'DRAFT' }], totalCount: 25 };
  const request = vi.mocked(apiRequest).mockResolvedValueOnce(all).mockResolvedValueOnce(all)
    .mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce({ rows: [{ id: 'b', status: 'REVIEW_REQUIRED' }], totalCount: 1 })
    .mockResolvedValueOnce(all);
  render(<InstructorPaymentPage organizationId="fixture-organization" />);
  await screen.findByText('초안');
  fireEvent.click(screen.getByText('2페이지', { selector: 'button' }));
  await screen.findByText('초안');
  const select = screen.getByRole('combobox', { name: '지급 상태' });
  fireEvent.mouseDown(select);
  fireEvent.click(await screen.findByText('검토 필요'));
  fireEvent.click(await retryButton());
  expect(await screen.findByRole('cell', { name: '검토 필요' })).toBeVisible();
  fireEvent.mouseDown(select);
  fireEvent.click(await screen.findByText('전체 상태'));
  await screen.findByText('초안');
  const first = '/api/instructor-payments?page=1&size=20&keyword=&year=2026&season=WINTER&organizationId=fixture-organization';
  const filtered = first + '&status=REVIEW_REQUIRED';
  expect(request.mock.calls.map(([url]) => url)).toEqual([first, first.replace('page=1', 'page=2'), filtered, filtered, first]);
});

it.each([
  ['분기', 'seasonCode'], ['상태', 'status'], ['세무구분', 'taxMode'],
])('sorts payments by %s in both directions without finance access', async (title, field) => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({ hasPermission: () => false });
  const request = vi.mocked(apiRequest).mockResolvedValue({ rows: [{ id: 'a', status: 'DRAFT' }], totalCount: 1 });
  render(<InstructorPaymentPage organizationId="fixture-organization" />);
  await screen.findByText('초안');
  for (const direction of ['asc', 'desc']) {
    fireEvent.click(screen.getByRole('button', { name: title }));
    await screen.findByText('초안');
    expect(request.mock.calls.at(-1)?.[0]).toContain('&organizationId=fixture-organization&sort=' + field + '%2C' + direction);
  }
});

it('returns to page one on a payment sort and retains the order across pages and retries', async () => {
  vi.mocked(useAuth, { partial: true, deep: true }).mockReturnValue({
    user: { businessYear: 2026, seasonCode: 'WINTER' },
    hasPermission: (_, action) => action === 'READ_FINANCE',
  });
  const request = vi.mocked(apiRequest);
  const data = { rows: [{ id: 'a', status: 'DRAFT' }], totalCount: 25 };
  request.mockResolvedValueOnce(data).mockResolvedValueOnce(data)
    .mockRejectedValueOnce(new Error('unavailable')).mockResolvedValue(data);
  render(<InstructorPaymentPage organizationId="fixture-organization" />);
  await screen.findByText('초안');
  await clickAndSettle(screen.getByText('2페이지', { selector: 'button' }));
  paymentCell('초안');
  await clickAndSettle(screen.getByText('기본금액', { selector: 'button' }));
  await clickAndSettle(await retryButton());
  paymentCell('초안');
  await clickAndSettle(screen.getByText('2페이지', { selector: 'button' }));
  paymentCell('초안');
  await clickAndSettle(screen.getByText('기본금액', { selector: 'button' }));
  paymentCell('초안');
  const filters = '&size=20&keyword=&year=2026&season=WINTER&organizationId=fixture-organization';
  expect(request.mock.calls.slice(2).map(([url]) => url)).toEqual([
    [1, 'asc'], [1, 'asc'], [2, 'asc'], [1, 'desc'],
  ].map(([page, direction]) => `/api/instructor-payments?page=${page}${filters}&sort=baseFee%2C${direction}`));
});

it('opens the missing amount count on page one and keeps the organization and mismatch filters', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (_, action) => action === 'READ_FINANCE',
  });
  const data = { rows: [{ id: 'a', status: 'DRAFT' }], totalCount: 25, missingCounts: { actualPaid: 3 } };
  const request = vi.mocked(apiRequest).mockResolvedValueOnce(data).mockResolvedValueOnce(data)
    .mockResolvedValueOnce({ ...data, rows: [{ id: 'c', status: 'PARTIAL' }] })
    .mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce({ rows: [{ id: 'b', status: 'REVIEWED' }], totalCount: 3, missingCounts: { actualPaid: 3 } })
    .mockResolvedValueOnce(data);
  render(<InstructorPaymentPage organizationId="fixture-organization" />);
  await screen.findByText('초안');
  await clickAndSettle(screen.getByRole('checkbox', { name: '금액 불일치만' }));
  paymentCell('초안');
  await clickAndSettle(screen.getByText('2페이지', { selector: 'button' }));
  paymentCell('부분 지급');
  await clickAndSettle(screen.getByRole('button', { name: '실제 지급액 미확인 3건 보기' }));
  await clickAndSettle(await retryButton());
  paymentCell('검토');
  await clickAndSettle(screen.getByRole('button', { name: '실제 지급액 미확인 필터 해제' }));
  paymentCell('초안');
  const first = '/api/instructor-payments?page=1&size=20&keyword=&organizationId=fixture-organization&mismatchOnly=true';
  const missing = first + '&missingAmount=actualPaid';
  expect(request.mock.calls.slice(2).map(([url]) => url)).toEqual([
    first.replace('page=1', 'page=2'), missing, missing, first,
  ]);
});

it('shows filtered totals and missing counts separately from the current page', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'INSTRUCTOR_PAYMENT' && action === 'READ_FINANCE',
  });
  vi.mocked(apiRequest).mockResolvedValue({
    rows: [{ id: 'one', sourceNet: '1.0000' }], totalCount: 23,
    totals: { sourceNet: '100000000000001.2500', actualPaid: '0', withholdingTax: '9000' },
    missingCounts: { sourceNet: 2, actualPaid: 3, otherAmount: 23 },
  });
  render(<InstructorPaymentPage />);
  expect(await screen.findByText('100,000,000,000,001.2500')).toBeVisible();
  expect(screen.getByText('0')).toBeVisible();
  expect(screen.getByText('9,000')).toBeVisible();
  expect(screen.getByText('미확인 2건')).toBeVisible();
  expect(screen.getByText('미확인 3건')).toBeVisible();
  expect(screen.getByText('미확인 23건')).toBeVisible();
});

it('retries the payment list with the same organization and work period', async () => {
  vi.mocked(useAuth, { partial: true, deep: true }).mockReturnValue({
    user: { businessYear: 2026, seasonCode: 'WINTER' },
    hasPermission: () => false,
  });
  vi.mocked(apiRequest).mockRejectedValueOnce(new Error('Payment list unavailable'))
    .mockResolvedValueOnce({
      rows: [{ id: 'draft-1', status: 'DRAFT', taxMode: 'REVIEW' }],
      totalCount: 1,
    });
  render(<InstructorPaymentPage organizationId="fixture-organization" />);

  const error = await screen.findByText('강사료 지급현황을 불러오지 못했습니다.');
  expect(screen.getByRole('table')).toHaveAttribute('data-load-failed', 'true');
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  expect(await screen.findByText('검토 필요')).toBeVisible();
  expect(screen.getByRole('table')).toHaveAttribute('data-load-failed', 'false');
  expect(error).not.toBeInTheDocument();
  const url = '/api/instructor-payments?page=1&size=20&keyword=&year=2026&season=WINTER&organizationId=fixture-organization';
  expect(vi.mocked(apiRequest).mock.calls.map(([requestUrl]) => requestUrl)).toEqual([url, url]);
});

it('returns to the last available page after retrying a shrinking payment list', async () => {
  vi.mocked(useAuth, { partial: true, deep: true }).mockReturnValue({
    user: { businessYear: 2026, seasonCode: 'WINTER' }, hasPermission: () => false,
  });
  const request = vi.mocked(apiRequest);
  request.mockResolvedValueOnce({ rows: [{ id: 'draft-1', status: 'DRAFT' }], totalCount: 21 })
    .mockRejectedValueOnce(new Error('Payment list unavailable'))
    .mockResolvedValueOnce({ rows: [], totalCount: 1 })
    .mockResolvedValueOnce({ rows: [{ id: 'submitted-1', status: 'SUBMITTED' }], totalCount: 1 });
  render(<InstructorPaymentPage organizationId="fixture-organization" />);

  expect(await screen.findByText('초안')).toBeVisible();
  fireEvent.click(screen.getByText('2페이지', { selector: 'button' }));
  fireEvent.click(await retryButton());

  expect(await screen.findByText('요청')).toBeVisible();
  const filters = '&size=20&keyword=&year=2026&season=WINTER&organizationId=fixture-organization';
  expect(request.mock.calls.map(([url]) => url)).toEqual([1, 2, 2, 1]
    .map((page) => `/api/instructor-payments?page=${page}${filters}`));
});

it('compares the original and completed transfers to the expected amount without rounding', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'INSTRUCTOR_PAYMENT' && action === 'READ_FINANCE',
  });
  vi.mocked(apiRequest).mockResolvedValue({
    rows: [
      { id: 'subwon', status: 'PAID', netExpected: '99999999999999', sourceNet: '99999999999999.0001', actualPaid: '99999999998999' },
      { id: 'partial', status: 'PARTIAL', netExpected: '8000', sourceNet: '8000.0000', actualPaid: '1000' },
      { id: 'unknown', status: 'PAID', netExpected: null, sourceNet: '3000.0000', actualPaid: '4000' },
      { id: 'zero', status: 'PAID', netExpected: '9007199254740992', sourceNet: '0.0000', actualPaid: '9007199254740993' },
      { id: 'missing', status: 'DRAFT', netExpected: '100', sourceNet: null, actualPaid: null },
    ], totalCount: 5, totals: {}, missingCounts: {},
  });
  render(<InstructorPaymentPage />);
  expect(await screen.findByText('99,999,999,999,999.0001')).toBeVisible();
  expect(screen.getByText('8,000.0000')).toBeVisible();
  expect(screen.getAllByText(/^예정 대비/).map((item) => item.textContent)).toEqual([
    '예정 대비 +0.0001원', '예정 대비 -1,000원', '예정 대비 -9,007,199,254,740,992원', '예정 대비 +1원',
  ]);
});

it.each([true, false])('uses the Korean work period and gates financial columns (%s)', async (finance) => {
  vi.mocked(useAuth).mockReturnValue({
    user: { userId: 'actor-1', loginId: 'fixture', displayName: '가상 사용자', roles: [], permissions: [],
      mustChangePassword: false, businessDate: '2026-02-01', businessYear: 2026, seasonCode: 'WINTER' },
    loading: false, login: vi.fn(), logout: vi.fn(), refreshMe: vi.fn(), setUser: vi.fn(),
    hasPermission: (resource, action) => resource === 'INSTRUCTOR_PAYMENT' && action === 'READ_FINANCE' && finance,
  });
  vi.mocked(apiRequest).mockResolvedValue({
    rows: [{ id: 'draft-1', status: 'DRAFT', taxMode: 'REVIEW', sourceNet: '99999999999999.1234',
      netExpected: '99999999999999', otherAmount: '12345' }],
    totalCount: 1, totals: {}, missingCounts: {},
  });

  render(<InstructorPaymentPage />);

  expect(await screen.findByText('검토 필요')).toBeInTheDocument();
  expect(vi.mocked(apiRequest).mock.calls[0]?.[0]).toBe(
    '/api/instructor-payments?page=1&size=20&keyword=&year=2026&season=WINTER',
  );
  if (finance) {
    expect(screen.getByRole('columnheader', { name: '기타비용' })).toBeVisible();
    expect(screen.getByText('12,345')).toBeVisible();
    expect(screen.getByText('예정 대비 +0.1234원')).toBeVisible();
    expect(screen.getByRole('columnheader', { name: '원본 실지급액' })).toBeInTheDocument();
    expect(screen.getByText('99,999,999,999,999.1234')).toBeInTheDocument();
  } else {
    expect(screen.queryByRole('checkbox', { name: '금액 불일치만' })).not.toBeInTheDocument();
    expect(screen.queryByRole('columnheader', { name: '기타비용' })).not.toBeInTheDocument();
    expect(screen.queryByText('12,345')).not.toBeInTheDocument();
    expect(screen.queryByText(/^예정 대비/)).not.toBeInTheDocument();
    expect(screen.queryByRole('columnheader', { name: '원본 실지급액' })).not.toBeInTheDocument();
    expect(screen.queryByText('99,999,999,999,999.1234')).not.toBeInTheDocument();
  }
});
