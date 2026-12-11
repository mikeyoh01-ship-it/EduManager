import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { PlatformContractPage } from './PlatformContractPage';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));
vi.mock('../../components/CommonDataGrid/CommonDataGrid', () => ({
  CommonDataGrid: ({ columns, rows, loadFailed }: {
    columns: { key: string; renderCell?: (row: object) => ReactNode }[];
    rows: object[];
    loadFailed?: boolean;
  }) => <div data-testid="platform-grid" data-load-failed={loadFailed}>{rows.map((row) => columns.map((column) => (
    <div key={column.key}>{column.renderCell?.(row)}</div>
  )))}</div>,
}));

afterEach(() => vi.resetAllMocks());

it.each([true, false])('shows the latest renewal notice only with task read permission (%s)', async (allowed) => {
  vi.mocked(useAuth).mockReturnValue({
    user: null, loading: false, login: vi.fn(), logout: vi.fn(), refreshMe: vi.fn(), setUser: vi.fn(),
    hasPermission: (resource, action) => resource === 'TASK' && action === 'READ' && allowed,
  });
  vi.mocked(apiRequest).mockResolvedValue({
    rows: [{ id: 'contract-1', status: '확정', renewalLeadDays: 7, renewalDueDate: '2026-12-07' }],
    totalCount: 1,
  });

  render(<PlatformContractPage />);
  await waitFor(() => expect(screen.getByText('확정')).toBeInTheDocument());
  if (allowed) {
    expect(screen.getByText('종료 7일 전')).toHaveAttribute('title', '2026-12-07');
  } else {
    expect(screen.queryByText('종료 7일 전')).not.toBeInTheDocument();
  }
});

it('retries a failed platform contract list with the same organization filter', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({ hasPermission: () => false });
  vi.mocked(apiRequest).mockRejectedValueOnce(new Error('Platform list unavailable'))
    .mockResolvedValueOnce({ rows: [{ id: 'contract-1', status: '확정' }], totalCount: 1 });
  render(<PlatformContractPage organizationId="fixture-organization" />);

  const error = await screen.findByText('플랫폼 계약 목록을 불러오지 못했습니다.');
  expect(screen.getByTestId('platform-grid')).toHaveAttribute('data-load-failed', 'true');
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  expect(await screen.findByText('확정')).toBeVisible();
  expect(screen.getByTestId('platform-grid')).toHaveAttribute('data-load-failed', 'false');
  expect(error).not.toBeInTheDocument();
  const urls = vi.mocked(apiRequest).mock.calls.map(([url]) => url);
  expect(urls).toHaveLength(2);
  expect(urls[1]).toBe(urls[0]);
  expect(urls[1]).toContain('organizationId=fixture-organization');
});
