import { render, screen } from '@testing-library/react';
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
  CommonDataGrid: ({ columns, rows, actions }: {
    columns: { key: string; title: string; renderCell?: (row: object) => ReactNode }[];
    rows: object[];
    actions: ReactNode;
  }) => <>{actions}<table><thead><tr>{columns.map((column) => (
    <th key={column.key}>{column.title}</th>
  ))}</tr></thead><tbody>{rows.map((row) => (
    <tr key={String(Reflect.get(row, 'id'))}>{columns.map((column) => (
      <td key={column.key}>{column.renderCell?.(row)}</td>
    ))}</tr>
  ))}</tbody></table></>,
}));

afterEach(() => vi.resetAllMocks());

it.each([true, false])('uses the Korean work period and gates financial columns (%s)', async (finance) => {
  vi.mocked(useAuth).mockReturnValue({
    user: { userId: 'actor-1', loginId: 'fixture', displayName: '가상 사용자', roles: [], permissions: [],
      mustChangePassword: false, businessDate: '2026-02-01', businessYear: 2026, seasonCode: 'WINTER' },
    loading: false, login: vi.fn(), logout: vi.fn(), refreshMe: vi.fn(), setUser: vi.fn(),
    hasPermission: (resource, action) => resource === 'INSTRUCTOR_PAYMENT' && action === 'READ_FINANCE' && finance,
  });
  vi.mocked(apiRequest).mockResolvedValue({
    rows: [{ id: 'draft-1', status: 'DRAFT', taxMode: 'REVIEW', sourceNet: '99999999999999.1234' }],
    totalCount: 1, totals: {}, missingCounts: {},
  });

  render(<InstructorPaymentPage />);

  expect(await screen.findByText('검토 필요')).toBeInTheDocument();
  expect(vi.mocked(apiRequest).mock.calls[0]?.[0]).toBe(
    '/api/instructor-payments?page=1&size=20&keyword=&year=2026&season=WINTER',
  );
  if (finance) {
    expect(screen.getByRole('columnheader', { name: '원본 실지급액' })).toBeInTheDocument();
    expect(screen.getByText('99,999,999,999,999.1234')).toBeInTheDocument();
  } else {
    expect(screen.queryByRole('columnheader', { name: '원본 실지급액' })).not.toBeInTheDocument();
    expect(screen.queryByText('99,999,999,999,999.1234')).not.toBeInTheDocument();
  }
});
