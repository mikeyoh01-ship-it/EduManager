import { render, screen } from '@testing-library/react';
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
  CommonDataGrid: ({ columns, actions }: { columns: { key: string; title: string }[]; actions?: ReactNode }) => (
    <>{actions}<ul>{columns.map((column) => <li key={column.key}>{column.title}</li>)}</ul></>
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
});
