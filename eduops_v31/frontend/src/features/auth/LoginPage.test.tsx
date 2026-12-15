import { act, fireEvent, render, screen, waitFor, type RenderOptions } from '@testing-library/react';
import { App } from '../../App';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import type { AuthMeResponse } from '../../types/api';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
  clearCachedCsrf: vi.fn(),
  setUnauthorizedHandler: vi.fn(),
}));
vi.mock('../dashboard/DashboardPage', () => { throw new Error('Dashboard module unavailable'); });

beforeEach(() => { vi.mocked(apiRequest).mockReset(); });

function renderRoute(path = '/', options?: RenderOptions) {
  window.history.replaceState(null, '', path);
  render(<App />, options);
}

function authError(status: number) {
  return new ApiClientError(status, { code: 'HTTP_' + status, message: 'fixture', fieldErrors: {}, requestId: '' });
}

describe('LoginPage', () => {
  it('offers a retry when the session check times out', async () => {
    vi.useFakeTimers();
    try {
      vi.mocked(apiRequest).mockImplementationOnce((_, init) => new Promise((_, reject) => {
        init?.signal?.addEventListener('abort', () => reject(new DOMException('Timeout', 'AbortError')));
      }));
      renderRoute();
      await act(async () => { await vi.advanceTimersByTimeAsync(15000); });
      expect(screen.getByRole('button', { name: '세션 확인 다시 시도' })).toBeVisible();
    } finally { vi.useRealTimers(); }
  });

  it('renders the employee login form when the session check returns 401', async () => {
    vi.mocked(apiRequest).mockRejectedValueOnce(authError(401));
    renderRoute();

    expect(await screen.findByText(/직원 로그인/)).toBeInTheDocument();
    expect(screen.getByPlaceholderText('직원 아이디')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '로그인' })).toBeInTheDocument();
    expect(screen.queryByText(/Demo1234/)).not.toBeInTheDocument();
  });

  it('shows the API error after a failed login', async () => {
    const message = '아이디 또는 비밀번호가 올바르지 않습니다.';
    vi.mocked(apiRequest)
      .mockRejectedValueOnce(authError(401))
      .mockRejectedValueOnce(new ApiClientError(401, {
        code: 'INVALID_CREDENTIALS', message, fieldErrors: {}, requestId: '',
      }));
    renderRoute();

    fireEvent.change(await screen.findByLabelText('아이디'), { target: { value: 'test-employee' } });
    fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'invalid-test-password' } });
    fireEvent.click(screen.getByRole('button', { name: '로그인' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(message);
    expect(vi.mocked(apiRequest).mock.calls.map(([url]) => url)).toEqual(['/api/auth/me', '/api/auth/login']);
  });
});

describe('Authenticated routes', () => {
  const employee: AuthMeResponse = {
    userId: 'employee-1', loginId: 'employee', displayName: '테스트 직원', roles: [], permissions: [],
    mustChangePassword: false, businessDate: '2026-12-11', businessYear: 2026, seasonCode: 'SECOND_HALF',
  };

  async function submitLogin() {
    renderRoute('/course-runs?year=2025');
    fireEvent.change(await screen.findByLabelText('아이디', {}, { timeout: 5000 }), { target: { value: ' employee ' } });
    fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'fixture-password' } });
    fireEvent.click(screen.getByRole('button', { name: '로그인' }));
  }

  it('aborts a stalled login after 15 seconds and checks the session once', async () => {
    const request = vi.mocked(apiRequest).mockRejectedValueOnce(authError(401))
      .mockImplementationOnce((_, init) => new Promise((_, reject) => {
        init?.signal?.addEventListener('abort', () => reject(new DOMException('Timeout', 'AbortError')));
      })).mockRejectedValueOnce(authError(401));
    renderRoute();
    fireEvent.change(await screen.findByLabelText('아이디', {}, { timeout: 5000 }), { target: { value: 'employee' } });
    fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'fixture-password' } });
    const submit = screen.getByRole('button', { name: '로그인' });
    vi.useFakeTimers();
    try {
      await act(async () => { fireEvent.click(submit); });
      expect(request).toHaveBeenCalledTimes(2);
      await act(async () => { await vi.advanceTimersByTimeAsync(15000); });
      expect(request.mock.calls.map(([url]) => url)).toEqual(['/api/auth/me', '/api/auth/login', '/api/auth/me']);
    } finally { vi.useRealTimers(); }
  });

  it('recovers a lost login response by checking the session without resending credentials', async () => {
    const request = vi.mocked(apiRequest).mockRejectedValueOnce(authError(401))
      .mockRejectedValueOnce(new TypeError('lost response')).mockResolvedValueOnce(employee);
    await submitLogin();
    expect(await screen.findByText('접근 권한 없음 (403)', {}, { timeout: 5000 })).toBeVisible();
    expect(window.location.search).toBe('?year=2025');
    expect(request.mock.calls.map(([url]) => url)).toEqual(['/api/auth/me', '/api/auth/login', '/api/auth/me']);
    expect(request.mock.calls[2][1]?.body).toBeUndefined();
  });

  it('requires a fresh login when the session is absent after a gateway error', async () => {
    const request = vi.mocked(apiRequest).mockRejectedValueOnce(authError(401))
      .mockRejectedValueOnce(authError(502)).mockRejectedValueOnce(authError(401));
    await submitLogin();
    expect(await screen.findByText('로그인 상태를 확인했지만 활성 세션이 없습니다. 다시 로그인해 주세요.',
      {}, { timeout: 5000 })).toBeVisible();
    expect(screen.getByLabelText('비밀번호')).toHaveValue('');
    expect(request.mock.calls.map(([url]) => url)).toEqual(['/api/auth/me', '/api/auth/login', '/api/auth/me']);
    request.mockRejectedValueOnce(authError(502)).mockRejectedValueOnce(authError(401));
    fireEvent.change(screen.getByLabelText('아이디'), { target: { value: 'employee' } });
    fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'fixture-password' } });
    fireEvent.click(screen.getByRole('button', { name: '로그인' }));
    await waitFor(() => expect(request).toHaveBeenCalledTimes(5));
    await waitFor(() => expect(screen.getByLabelText('비밀번호')).toHaveValue(''));
  });

  it('checks the original account even after retrying a failed recovery check', async () => {
    const request = vi.mocked(apiRequest).mockRejectedValueOnce(authError(401))
      .mockRejectedValueOnce(authError(504)).mockRejectedValueOnce(authError(503))
      .mockResolvedValueOnce({ ...employee, loginId: 'different' }).mockResolvedValueOnce({ loggedOut: true });
    await submitLogin();
    fireEvent.click(await screen.findByRole('button', { name: '세션 확인 다시 시도' }, { timeout: 5000 }));
    const end = await screen.findByRole('button', { name: '기존 세션 로그아웃' });
    expect(screen.queryByText('접근 권한 없음 (403)')).not.toBeInTheDocument();
    fireEvent.click(end);
    expect(await screen.findByLabelText('아이디', {}, { timeout: 5000 })).toBeVisible();
    expect(request.mock.calls.map(([url]) => url)).toEqual([
      '/api/auth/me', '/api/auth/login', '/api/auth/me', '/api/auth/me', '/api/auth/logout',
    ]);
  });

  it('retries an unavailable session check without opening login or changing the requested URL', async () => {
    const request = vi.mocked(apiRequest).mockClear().mockRejectedValueOnce(new TypeError('offline'))
      .mockRejectedValueOnce(authError(503)).mockResolvedValueOnce(employee);
    renderRoute('/course-runs?year=2025');
    for (let attempt = 1; attempt <= 2; attempt++) {
      const retry = await screen.findByRole('button', { name: '세션 확인 다시 시도' });
      expect(screen.queryByLabelText('아이디')).not.toBeInTheDocument();
      expect(request).toHaveBeenCalledTimes(attempt);
      fireEvent.click(retry);
    }
    expect(await screen.findByText('접근 권한 없음 (403)', {}, { timeout: 10000 })).toBeVisible();
    expect(window.location.search).toBe('?year=2025');
    expect(request.mock.calls.map(([url]) => url)).toEqual(Array(3).fill('/api/auth/me'));
  });

  it('hides work immediately and retries logout until the server confirms the session ended', async () => {
    const request = vi.mocked(apiRequest).mockClear().mockResolvedValueOnce(employee)
      .mockRejectedValueOnce(new TypeError('offline')).mockRejectedValueOnce(authError(401));
    renderRoute('/course-runs');
    fireEvent.click(await screen.findByRole('button', { name: '로그아웃' }, { timeout: 10000 }));
    const retry = await screen.findByRole('button', { name: '로그아웃 다시 시도' });
    expect(screen.queryByText('접근 권한 없음 (403)')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('아이디')).not.toBeInTheDocument();
    fireEvent.click(retry);
    expect(await screen.findByLabelText('아이디', {}, { timeout: 5000 })).toBeVisible();
    expect(request.mock.calls.map(([url]) => url)).toEqual(['/api/auth/me', '/api/auth/logout', '/api/auth/logout']);
  });

  it('keeps the requested education filters across login and unmounts the page on logout', async () => {
    const request = vi.mocked(apiRequest).mockClear().mockImplementation(async (url) => {
      if (url === '/api/auth/me') throw authError(401);
      if (url === '/api/auth/login') return { ...employee, permissions: ['COURSE_RUN:READ'] };
      if (url === '/api/auth/logout') return undefined;
      if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
      if (url.startsWith('/api/course-runs?')) return {
        rows: [{ id: 'run-link', courseName: '링크로 조회한 교육', status: 'CONFIRMED' }], totalCount: 1,
      };
      throw new Error(`Unexpected request: ${url}`);
    });
    renderRoute('/course-runs?year=2025&season=WINTER');
    fireEvent.change(await screen.findByLabelText('아이디'), { target: { value: 'fixture' } });
    fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'fixture-password' } });
    expect(request.mock.calls.map(([url]) => url)).toEqual(['/api/auth/me']);
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '로그인' })); });
    // The authenticated router and the requested page are separate lazy imports.
    await act(async () => { await vi.dynamicImportSettled(); });
    expect(await screen.findByText('링크로 조회한 교육', {}, { timeout: 10000 })).toBeVisible();
    expect(request.mock.calls.map(([url]) => url)).toContain('/api/course-runs?page=1&size=20&year=2025&season=WINTER');
    fireEvent.click(screen.getByRole('button', { name: '로그아웃' }));
    expect(await screen.findByLabelText('아이디', {}, { timeout: 5000 })).toBeVisible();
    expect(screen.queryByText('링크로 조회한 교육')).not.toBeInTheDocument();
  });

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

  it('opens the required password change without loading the dashboard', async () => {
    vi.mocked(apiRequest).mockClear().mockResolvedValueOnce({
      ...employee, permissions: ['DASHBOARD:READ'], mustChangePassword: true,
    });

    renderRoute('/dashboard', { onCaughtError: () => undefined });
    await waitFor(() => expect(screen.getByRole('dialog', { name: '초기 비밀번호 변경 필수' })).toBeVisible(), { timeout: 10000 });
    expect(screen.queryByText(/업무 화면을 표시하지 못했습니다/)).not.toBeInTheDocument();
    expect(vi.mocked(apiRequest).mock.calls.map(([url]) => url)).toEqual(['/api/auth/me']);
  });

  it('opens the requested education page only after a successful password change', async () => {
    const user = { ...employee, permissions: ['COURSE_RUN:READ'] };
    const request = vi.mocked(apiRequest).mockClear().mockImplementation(async (url) => {
      if (url === '/api/auth/me') return { ...user, mustChangePassword: true };
      if (url === '/api/auth/change-password') return user;
      if (url === '/api/course-runs/options') return { seasons: [], organizations: [], courses: [] };
      if (url.startsWith('/api/course-runs?')) return {
        rows: [{ id: 'run-2', courseName: '변경 후 교육', status: 'CONFIRMED' }], totalCount: 1,
      };
      throw new Error(`Unexpected request: ${url}`);
    });
    renderRoute('/course-runs');
    await screen.findByRole('dialog', { name: '초기 비밀번호 변경 필수' }, { timeout: 10000 });
    fireEvent.change(screen.getByLabelText('현재 비밀번호'), { target: { value: 'FixtureOld!123' } });
    for (const label of ['새 비밀번호', '새 비밀번호 확인']) {
      fireEvent.change(screen.getByLabelText(label), { target: { value: 'FixtureNew!123' } });
    }
    fireEvent.click(screen.getByRole('button', { name: '비밀번호 저장' }));
    expect(await screen.findByText('변경 후 교육', {}, { timeout: 10000 })).toBeVisible();
    expect(request.mock.calls.slice(0, 2).map(([url]) => url)).toEqual(['/api/auth/me', '/api/auth/change-password']);
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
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
