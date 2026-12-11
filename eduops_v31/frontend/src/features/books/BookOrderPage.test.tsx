import { fireEvent, render, screen } from '@testing-library/react';
import type { ReactNode } from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { BookOrderPage } from './BookOrderPage';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));
vi.mock('../../components/CommonDataGrid/CommonDataGrid', () => ({
  CommonDataGrid: ({ columns, actions, loadFailed }: { columns: { key: string; title: string }[]; actions?: ReactNode; loadFailed?: boolean }) => (
    <div data-testid="book-grid" data-load-failed={loadFailed}>
      {actions}<ul>{columns.map((column) => <li key={column.key}>{column.title}</li>)}</ul>
    </div>
  ),
}));

describe('BookOrderPage', () => {
  beforeEach(() => {
    vi.mocked(apiRequest).mockResolvedValue({ rows: [], totalCount: 0, totals: { netBookCost: '999999999999999999' } });
  });

  it.each([false, true])('shows financial columns when finance permission is %s', async (finance) => {
    const hasPermission = vi.fn((resource: string, action: string) =>
      resource === 'BOOK_ORDER' && action === 'READ_FINANCE' && finance);
    vi.mocked(useAuth).mockReturnValue({
      hasPermission, user: null, loading: false, login: vi.fn(), logout: vi.fn(),
      refreshMe: vi.fn(), setUser: vi.fn(),
    });

    render(<BookOrderPage />);

    expect(await screen.findByText('도서')).toBeInTheDocument();
    expect(Boolean(screen.queryByText('주문 단가'))).toBe(finance);
    expect(Boolean(screen.queryByText('품목 주문액'))).toBe(finance);
    if (finance) {
      expect(await screen.findByText('999,999,999,999,999,999원')).toBeInTheDocument();
    } else {
      expect(screen.queryByText('999,999,999,999,999,999원')).not.toBeInTheDocument();
    }
  });

  it('requests the selected organization and hides creation in history mode', async () => {
    vi.mocked(useAuth, { partial: true }).mockReturnValue({ hasPermission: () => true });
    render(<BookOrderPage organizationId="fixture-organization" />);

    expect(await screen.findByText('999,999,999,999,999,999원')).toBeInTheDocument();
    expect(apiRequest).toHaveBeenCalledWith(expect.stringContaining('organizationId=fixture-organization'),
      expect.objectContaining({ signal: expect.any(AbortSignal) }));
    expect(screen.queryByRole('button', { name: '교재 주문 등록' })).not.toBeInTheDocument();
  });

  it('retries a failed book order list with the same organization filter', async () => {
    vi.mocked(useAuth, { partial: true }).mockReturnValue({
      hasPermission: (resource, action) => resource === 'BOOK_ORDER' && action === 'READ_FINANCE',
    });
    vi.mocked(apiRequest).mockClear().mockRejectedValueOnce(new Error('Book order list unavailable'));
    render(<BookOrderPage organizationId="fixture-organization" />);

    const error = await screen.findByText('교재 주문을 불러오지 못했습니다.');
    expect(screen.getByTestId('book-grid')).toHaveAttribute('data-load-failed', 'true');
    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

    expect(await screen.findByText('999,999,999,999,999,999원')).toBeVisible();
    expect(screen.getByTestId('book-grid')).toHaveAttribute('data-load-failed', 'false');
    expect(error).not.toBeInTheDocument();
    const urls = vi.mocked(apiRequest).mock.calls.map(([url]) => url);
    expect(urls).toHaveLength(2);
    expect(urls[1]).toBe(urls[0]);
    expect(urls[1]).toContain('organizationId=fixture-organization');
  });
});
