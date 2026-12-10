import { fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { AuthProvider } from '../../app/AuthContext';
import { AppRouter } from '../../routes/AppRouter';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
  clearCachedCsrf: vi.fn(),
  setUnauthorizedHandler: vi.fn(),
}));

function renderLoginRoute() {
  render(
    <MemoryRouter>
      <AuthProvider>
        <AppRouter />
      </AuthProvider>
    </MemoryRouter>,
  );
}

describe('LoginPage', () => {
  it('renders the employee login form after the session check fails', async () => {
    vi.mocked(apiRequest).mockRejectedValueOnce(new Error('401'));
    renderLoginRoute();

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
    renderLoginRoute();

    fireEvent.change(await screen.findByLabelText('아이디'), { target: { value: 'test-employee' } });
    fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'invalid-test-password' } });
    fireEvent.click(screen.getByRole('button', { name: '로그인' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(message);
  });
});
