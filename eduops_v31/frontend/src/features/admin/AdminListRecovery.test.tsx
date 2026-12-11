import { act, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { AdminUsersPage } from './AdminUsersPage';
import { AuditLogPage } from './AuditLogPage';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));
vi.mock('../../components/CommonDataGrid/CommonDataGrid', () => ({
  CommonDataGrid: ({ keyword, onKeywordChange, totalCount, loadFailed }: {
    keyword: string; onKeywordChange: (value: string) => void; totalCount: number; loadFailed: boolean;
  }) => <>
    <input aria-label="검색어" value={keyword} onChange={(event) => onKeywordChange(event.target.value)} />
    <output data-load-failed={loadFailed}>{totalCount}</output>
  </>,
}));

afterEach(() => vi.resetAllMocks());

it.each([
  { Page: AdminUsersPage, error: '직원 목록 조회에 실패했습니다.' },
  { Page: AuditLogPage, error: '감사 이력 조회에 실패했습니다.' },
])('retries the current query after $error', async ({ Page, error }) => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({ hasPermission: () => false });
  let resolvePrevious!: (result: { rows: []; totalCount: number; totals: object }) => void;
  const previousRequest = new Promise((resolve) => { resolvePrevious = resolve; });
  const request = vi.mocked(apiRequest);
  request.mockReturnValueOnce(previousRequest)
    .mockRejectedValueOnce(new Error('List unavailable'))
    .mockResolvedValueOnce({ rows: [], totalCount: 2, totals: {} });

  render(<Page />);
  fireEvent.change(screen.getByRole('textbox', { name: '검색어' }), { target: { value: 'fixture' } });
  const alert = await screen.findByText(error);
  expect(request.mock.calls[0][1]?.signal?.aborted).toBe(true);
  expect(screen.getByRole('status')).toHaveAttribute('data-load-failed', 'true');
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  expect(await screen.findByText('2')).toBeVisible();
  await act(async () => resolvePrevious({ rows: [], totalCount: 99, totals: {} }));

  expect(screen.getByRole('status')).toHaveTextContent('2');
  expect(screen.getByRole('status')).toHaveAttribute('data-load-failed', 'false');
  expect(alert).not.toBeInTheDocument();
  expect(request).toHaveBeenCalledTimes(3);
  expect(request.mock.calls[2][0]).toBe(request.mock.calls[1][0]);
  expect(request.mock.calls[2][0]).toContain('keyword=fixture');
});
