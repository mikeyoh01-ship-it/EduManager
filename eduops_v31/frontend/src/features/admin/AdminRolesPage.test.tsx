import { fireEvent, render, screen } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { AdminRolesPage } from './AdminRolesPage';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));

afterEach(() => vi.resetAllMocks());

it('recovers the roles overview and blocks editing when the post-save refresh fails', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({ hasPermission: () => true });
  const overview = {
    roles: [{ code: 'STAFF', name: '직원' }],
    rolePermissions: { STAFF: [] },
    catalog: [{ resource: 'COURSE_RUN', action: 'READ', label: '교육 조회' }],
  };
  const request = vi.mocked(apiRequest);
  request.mockRejectedValueOnce(new Error('Overview unavailable'))
    .mockResolvedValueOnce(overview)
    .mockResolvedValueOnce(undefined)
    .mockRejectedValueOnce(new Error('Refresh unavailable'))
    .mockResolvedValueOnce({ ...overview, rolePermissions: { STAFF: ['COURSE_RUN:READ'] } });

  render(<AdminRolesPage />);
  const errorText = '역할 권한 정보를 불러오지 못했습니다.';
  await screen.findByText(errorText);
  expect(screen.queryByRole('status')).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  const permission = await screen.findByRole('checkbox');
  fireEvent.click(permission);
  const save = screen.getByRole('button', { name: '역할 권한 저장' });
  fireEvent.click(save);

  await screen.findByText(errorText);
  expect(permission).toBeDisabled();
  expect(save).toBeDisabled();
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  expect(await screen.findByRole('checkbox', { checked: true })).toBeEnabled();
  expect(screen.queryByText(errorText)).toBeNull();
  expect(request.mock.calls.map(([, options]) => options?.method ?? 'GET')).toEqual([
    'GET', 'GET', 'PUT', 'GET', 'GET',
  ]);
});
