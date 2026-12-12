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
  CommonDataGrid: ({ columns, rows, actions, loadFailed, onPageChange, totals = {}, sort, onSortChange }: {
    sort: string;
    onSortChange: (value: string) => void;
    columns: { key: string; title: string; sortable?: boolean; renderCell?: (row: object) => ReactNode;
      footerValue?: (totals: Record<string, unknown>) => ReactNode }[];
    totals?: Record<string, unknown>;
    rows: object[];
    actions: ReactNode;
    loadFailed?: boolean;
    onPageChange: (page: number) => void;
  }) => <>{actions}<button onClick={() => onPageChange(2)}>2페이지</button><table data-load-failed={loadFailed}><thead><tr>{columns.map((column) => (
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
    expect(screen.queryByRole('columnheader', { name: '기타비용' })).not.toBeInTheDocument();
    expect(screen.queryByText('12,345')).not.toBeInTheDocument();
    expect(screen.queryByText(/^예정 대비/)).not.toBeInTheDocument();
    expect(screen.queryByRole('columnheader', { name: '원본 실지급액' })).not.toBeInTheDocument();
    expect(screen.queryByText('99,999,999,999,999.1234')).not.toBeInTheDocument();
  }
});
