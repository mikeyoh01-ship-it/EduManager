import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { TaskChecklistPage } from './TaskChecklistPage';

vi.mock('../../api/client', async (original) => ({
  ...await original<typeof import('../../api/client')>(), apiRequest: vi.fn(),
}));
vi.mock('../../app/AuthContext', () => ({
  useAuth: () => ({
    hasPermission: (resource: string, action: string) => resource === 'TASK' && action === 'READ',
  }),
}));

it('내 담당만 선택하면 계약별 갱신 기한과 담당자를 같은 행에 표시한다', async () => {
  const notices = [
    { renewalLeadDays: 60, dueDate: '2026-11-01' },
    { renewalLeadDays: 30, dueDate: '2026-12-01' },
    { renewalLeadDays: 7, dueDate: '2026-12-24' },
  ].map((term) => ({
    ...term, id: String(term.renewalLeadDays), source: 'PLATFORM', taskType: 'PLATFORM_RENEWAL_NOTICE',
    organization: '가상 기관', subject: '가상 연말 계약', owner: '가상 담당자', status: 'PLANNED',
  }));
  const other = { ...notices[0], id: 'other', subject: '타 담당 계약', owner: '다른 담당자' };
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    const { pathname, searchParams } = new URL(url, 'https://example.test');
    if (pathname !== '/api/tasks') throw new Error('Unexpected endpoint');
    const rows = searchParams.get('mine') === 'true' ? notices : [...notices, other];
    return { rows, totalCount: rows.length };
  });

  render(<TaskChecklistPage />);
  await screen.findByText('타 담당 계약');
  fireEvent.click(screen.getByRole('checkbox', { name: '내 담당만' }));
  await waitFor(() => {
    expect(screen.queryByText('타 담당 계약')).toBeNull();
    expect(screen.getAllByText(/플랫폼 갱신 ·/)).toHaveLength(3);
  });
  for (const notice of notices) {
    const label = screen.getByText(`플랫폼 갱신 · ${notice.renewalLeadDays}일 전`);
    const row = within(label.closest('tr')!);
    for (const value of [notice.organization, notice.subject, notice.owner, notice.dueDate]) {
      expect(row.getByText(value)).toBeVisible();
    }
  }
});
