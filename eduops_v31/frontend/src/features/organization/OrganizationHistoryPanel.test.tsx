import { fireEvent, render, screen } from '@testing-library/react';
import { ConfigProvider } from 'antd';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { OrganizationHistoryPanel } from './OrganizationHistoryPanel';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));
vi.mock('../education/CourseRunPage', () => ({
  CourseRunPage: ({ organizationId }: { organizationId: string }) => <div>교육 이력 {organizationId}</div>,
}));
vi.mock('../books/BookOrderPage', () => ({ BookOrderPage: () => null }));
vi.mock('../platform/PlatformContractPage', () => ({ PlatformContractPage: () => null }));
vi.mock('../payment/InstructorPaymentPage', () => ({ InstructorPaymentPage: () => null }));

afterEach(() => vi.resetAllMocks());

it('retries the current organization search and opens the selected history', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && action === 'READ',
  });
  const request = vi.mocked(apiRequest);
  const searchUrl = '/api/organizations?keyword=fixture&size=20';
  let searchAttempts = 0;
  request.mockImplementation(async (url) => {
    if (url !== searchUrl) return { rows: [] };
    if (++searchAttempts === 1) throw new Error('Organization search unavailable');
    return { rows: [{ id: 'org-1', name: '가상 기관', active: true }] };
  });
  render(
    <ConfigProvider theme={{ token: { motion: false } }}>
      <OrganizationHistoryPanel />
    </ConfigProvider>,
  );

  const search = screen.getByRole('combobox', { name: '이력 조회 기관' });
  fireEvent.change(search, { target: { value: 'fixture' } });
  const error = await screen.findByText('기관 목록을 불러오지 못했습니다.');
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  expect(search).toHaveValue('fixture');
  fireEvent.click(await screen.findByText('가상 기관', {}, { timeout: 3000 }));
  expect(await screen.findByText('교육 이력 org-1')).toBeVisible();
  expect(error).not.toBeInTheDocument();
  expect(request.mock.calls.filter(([url]) => url === searchUrl)).toHaveLength(2);
});
