import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { TaskChecklistPage } from './TaskChecklistPage';

vi.mock('../../api/client', async (original) => ({
  ...await original<typeof import('../../api/client')>(), apiRequest: vi.fn(),
}));
const hasPermission = vi.hoisted(() => vi.fn(() => false));
vi.mock('../../app/AuthContext', () => ({ useAuth: () => ({ hasPermission }) }));
vi.mock('../../components/CommonDataGrid/CommonDataGrid', () => ({
  CommonDataGrid: ({ filters, rows, columns, loading }: {
    filters: ReactNode;
    rows: { id: string; owner: string }[];
    columns: { key: string; renderCell?: (row: object) => ReactNode }[];
    loading: boolean;
  }) => <>{filters}<section aria-busy={loading}>
    {rows.map(row => <div key={row.id}>
      {columns.find(column => column.key === 'settlementDelayed')?.renderCell?.(row)}
      {columns.find(column => column.key === 'taskType')?.renderCell?.(row)}<span>{row.owner}</span>
    </div>)}
  </section></>,
}));

it.each([true, false])('재무 조회 권한에 따라 정산 지연 표시와 필터를 제어한다 (%s)', async (allowed) => {
  hasPermission.mockReturnValue(allowed);
  const request = vi.mocked(apiRequest).mockReset().mockResolvedValue({
    rows: [{ id: 'task', taskType: 'RESULT_REPORT', owner: '담당자', settlementDelayed: true }], totalCount: 1,
  });
  render(<TaskChecklistPage />);
  await screen.findByText('담당자');
  const filter = screen.queryByRole('checkbox', { name: '정산 지연만' });
  expect(Boolean(filter)).toBe(allowed);
  expect(Boolean(screen.queryByText('✓ 정산 지연'))).toBe(allowed);
  expect(request.mock.calls[0][0]).not.toContain('settlementDelayedOnly');
  if (filter) {
    fireEvent.click(filter);
    await waitFor(() => expect(request.mock.calls[1][0]).toContain('settlementDelayedOnly=true'));
  }
});

it.each(['인계자', '인수자'])('인계 후 %s의 내 담당 목록과 전체 목록을 갱신한다', async (viewer) => {
  hasPermission.mockReturnValue(false);
  const notice = { id: 'notice', source: 'PLATFORM', taskType: 'PLATFORM_RENEWAL_NOTICE', renewalLeadDays: 7 };
  const request = vi.mocked(apiRequest).mockReset();
  const assigned = viewer === '인수자' ? [{ ...notice, owner: '인수자' }] : [];
  request.mockResolvedValueOnce({ rows: [{ ...notice, owner: '인계자' }], totalCount: 1 })
    .mockResolvedValueOnce({ rows: assigned, totalCount: assigned.length })
    .mockResolvedValueOnce({ rows: [{ ...notice, owner: '인수자' }], totalCount: 1 });

  render(<TaskChecklistPage />);
  await screen.findByText('인계자');
  const mine = screen.getByRole('checkbox', { name: '내 담당만' });
  fireEvent.click(mine);
  await waitFor(() => expect(screen.queryByText('인계자')).toBeNull());
  expect(request.mock.calls[1][0]).toMatch(/[?&]mine=true(&|$)/);
  expect(screen.queryAllByText('플랫폼 갱신 · 7일 전')).toHaveLength(assigned.length);

  fireEvent.click(mine);
  await waitFor(() => expect(document.querySelector('section[aria-busy=false]')).toBeTruthy());
  expect(screen.getAllByText('인수자')).toHaveLength(1);
  expect(request.mock.calls[2][0]).not.toContain('mine=');
  expect(screen.getAllByText('플랫폼 갱신 · 7일 전')).toHaveLength(1);
  expect(screen.queryByText('인계자')).toBeNull();
});
