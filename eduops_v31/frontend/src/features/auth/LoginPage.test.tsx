import { fireEvent, render, screen, waitFor, type RenderOptions } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { AuthProvider } from '../../app/AuthContext';
import { AppRouter } from '../../routes/AppRouter';
import type { AuthMeResponse } from '../../types/api';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
  clearCachedCsrf: vi.fn(),
  setUnauthorizedHandler: vi.fn(),
}));
vi.mock('../dashboard/DashboardPage', () => { throw new Error('Dashboard module unavailable'); });

function renderRoute(path = '/', options?: RenderOptions) {
  render(
    <MemoryRouter initialEntries={[path]}>
      <AuthProvider>
        <AppRouter />
      </AuthProvider>
    </MemoryRouter>, options,
  );
}

describe('LoginPage', () => {
  it('renders the employee login form after the session check fails', async () => {
    vi.mocked(apiRequest).mockRejectedValueOnce(new Error('401'));
    renderRoute();

    expect(await screen.findByText(/직원 로그인/)).toBeInTheDocument();
    expect(screen.getByPlaceholderText('직원 아이디')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '로그인' })).toBeInTheDocument();
    expect(screen.queryByText(/Demo1234/)).not.toBeInTheDocument();
  });

  it('shows the API error after a failed login', async () => {
    const message = '아이디 또는 비밀번호가 올바르지 않습니다.';
    vi.mocked(apiRequest)
      .mockRejectedValueOnce(new Error('401'))
      .mockRejectedValueOnce(new ApiClientError(401, {
        code: 'INVALID_CREDENTIALS', message, fieldErrors: {}, requestId: '',
      }));
    renderRoute();

    fireEvent.change(await screen.findByLabelText('아이디'), { target: { value: 'test-employee' } });
    fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'invalid-test-password' } });
    fireEvent.click(screen.getByRole('button', { name: '로그인' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(message);
  });
});

describe('Authenticated routes', () => {
  const employee: AuthMeResponse = {
    userId: 'employee-1', loginId: 'employee', displayName: '테스트 직원', roles: [], permissions: [],
    mustChangePassword: false, businessDate: '2026-12-11', businessYear: 2026, seasonCode: 'SECOND_HALF',
  };

  it('loads the education page after the session and permission checks', async () => {
    vi.mocked(apiRequest).mockImplementation(async (url) => {
      if (url === '/api/auth/me') return { ...employee, permissions: ['COURSE_RUN:READ'] };
      if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
      if (url.startsWith('/api/course-runs?')) return {
        rows: [{ id: 'run-1', courseName: '라우팅 테스트 교육', status: 'CONFIRMED' }], totalCount: 1,
      };
      throw new Error(`Unexpected request: ${url}`);
    });

    renderRoute('/course-runs');
    expect(await screen.findByText('라우팅 테스트 교육', {}, { timeout: 10000 })).toBeVisible();
  });

  it('shows the permission error without requesting the protected page data', async () => {
    vi.mocked(apiRequest).mockClear().mockResolvedValueOnce(employee);

    renderRoute('/course-runs');
    expect(await screen.findByText('접근 권한 없음 (403)')).toBeVisible();
    expect(vi.mocked(apiRequest).mock.calls.map(([url]) => url)).toEqual(['/api/auth/me']);
  });

  it('opens the required password change after the authenticated layout loads', async () => {
    vi.mocked(apiRequest).mockResolvedValueOnce({ ...employee, mustChangePassword: true });

    renderRoute('/course-runs');
    await waitFor(() => expect(screen.getByRole('dialog', { name: '초기 비밀번호 변경 필수' })).toBeVisible(), { timeout: 10000 });
  });

  it('offers a reload when the authenticated route module cannot be imported', async () => {
    vi.mocked(apiRequest).mockClear().mockResolvedValueOnce({ ...employee, permissions: ['DASHBOARD:READ'] });

    renderRoute('/dashboard', { onCaughtError: () => undefined });
    const notice = await screen.findByRole('alert', {}, { timeout: 10000 });
    expect(notice).toHaveTextContent('업무 화면을 표시하지 못했습니다. 새로고침해 다시 시도하세요.');
    expect(screen.getByRole('button', { name: '새로고침' })).toBeEnabled();
    expect(vi.mocked(apiRequest).mock.calls.map(([url]) => url)).toEqual(['/api/auth/me']);
  });
});
