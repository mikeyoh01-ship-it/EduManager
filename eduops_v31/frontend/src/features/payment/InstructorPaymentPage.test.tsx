import { fireEvent, render, screen } from '@testing-library/react';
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
  fireEvent.click(screen.getByRole('button', { name: '조회' }));
  fireEvent.click(screen.getByRole('button', { name: '2페이지' }));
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
  const submit = screen.getByRole('button', { name: '조회' });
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
  fireEvent.click(screen.getByRole('button', { name: '조회' }));
  for (const [name, option] of [['분기', '하계'], ['지급 상태', '승인'], ['세무구분', '면세']]) {
    fireEvent.mouseDown(screen.getByRole('combobox', { name }));
    fireEvent.click(await screen.findByText(option));
  }
  fireEvent.click(screen.getByRole('checkbox', { name: '금액 불일치만' }));
  for (const name of ['실제 지급액 미확인 3건 보기', '30행', '기관', '2페이지']) {
    fireEvent.click(await screen.findByRole('button', { name }));
  }
  const org = '&organizationId=fixture-organization';
  const sort = '&sort=organizationName%2Casc';
  expect(request.mock.calls.at(-1)?.[0]).toBe('/api/instructor-payments?page=2&size=30&keyword=test&year=2026&season=SUMMER'
    + org + '&status=APPROVED&taxMode=EXEMPT&mismatchOnly=true&missingAmount=actualPaid' + sort);
  fireEvent.change(input, { target: { value: '미제출' } });
  const before = request.mock.calls.length;
  fireEvent.click(screen.getByRole('button', { name: '조회 조건 초기화' }));
  await screen.findByRole('cell', { name: '초안' });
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
  fireEvent.click(screen.getByRole('button', { name: '2페이지' }));
  await screen.findByText('초안');
  const filter = screen.getByRole('checkbox', { name: '금액 불일치만' });
  fireEvent.click(filter);
  fireEvent.click(await screen.findByRole('button', { name: '다시 시도' }));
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
  fireEvent.click(await screen.findByText('초안'));
  await screen.findByRole('cell', { name: '초안' });
  fireEvent.click(screen.getByRole('button', { name: '2페이지' }));
  await screen.findByRole('cell', { name: '초안' });
  const select = screen.getByRole('combobox', { name: '세무구분' });
  fireEvent.mouseDown(select);
  fireEvent.click(await screen.findByText('VAT 포함'));
  fireEvent.click(await screen.findByRole('button', { name: '다시 시도' }));
  expect(await screen.findByRole('cell', { name: 'VAT 포함' })).toBeVisible();
  fireEvent.mouseDown(select);
  fireEvent.click(await screen.findByText('전체 세무구분'));
  await screen.findByRole('cell', { name: '초안' });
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
  fireEvent.click(screen.getByRole('button', { name: '2페이지' }));
  await screen.findByText('초안');
  const select = screen.getByRole('combobox', { name: '지급 상태' });
  fireEvent.mouseDown(select);
  fireEvent.click(await screen.findByText('검토 필요'));
  fireEvent.click(await screen.findByRole('button', { name: '다시 시도' }));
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
  fireEvent.click(screen.getByRole('button', { name: '2페이지' }));
  await screen.findByText('초안');
  fireEvent.click(screen.getByRole('button', { name: '기본금액' }));
  fireEvent.click(await screen.findByRole('button', { name: '다시 시도' }));
  await screen.findByText('초안');
  fireEvent.click(screen.getByRole('button', { name: '2페이지' }));
  await screen.findByText('초안');
  fireEvent.click(screen.getByRole('button', { name: '기본금액' }));
  await screen.findByText('초안');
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
  fireEvent.click(screen.getByRole('checkbox', { name: '금액 불일치만' }));
  await screen.findByText('초안');
  fireEvent.click(screen.getByRole('button', { name: '2페이지' }));
  await screen.findByText('부분 지급');
  fireEvent.click(screen.getByRole('button', { name: '실제 지급액 미확인 3건 보기' }));
  fireEvent.click(await screen.findByRole('button', { name: '다시 시도' }));
  expect(await screen.findByRole('cell', { name: '검토' })).toBeVisible();
  fireEvent.click(screen.getByRole('button', { name: '실제 지급액 미확인 필터 해제' }));
  await screen.findByText('초안');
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
  fireEvent.click(screen.getByRole('button', { name: '2페이지' }));
  fireEvent.click(await screen.findByRole('button', { name: '다시 시도' }));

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
