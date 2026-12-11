import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { BookOrderCreateModal } from './BookOrderCreateModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
});

it('retries the order options and enables registration when the options load', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  const request = vi.mocked(apiRequest);
  request.mockRejectedValueOnce(new Error('Order options unavailable')).mockResolvedValueOnce({
    organizations: [{ id: 'org-1', name: '가상 기관' }],
    suppliers: [{ id: 'supplier-1', name: '가상 공급처' }],
    books: [{ id: 'book-1', name: '가상 교재' }],
    years: [2026],
    runs: [],
  });
  const onCreate = vi.fn();
  render(<BookOrderCreateModal onClose={vi.fn()} onCreate={onCreate} />);

  const error = await screen.findByText('주문 등록 정보를 불러오지 못했습니다.');
  const submit = screen.getByRole('button', { name: '등록' });
  expect(submit).toBeDisabled();
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  await waitFor(() => expect(submit).toBeEnabled());
  expect(error).not.toBeInTheDocument();
  expect(screen.getByLabelText<HTMLInputElement>('주문일').value).toMatch(/^\d{4}-\d{2}-\d{2}$/);
  expect(onCreate).not.toHaveBeenCalled();
  expect(request.mock.calls).toEqual([
    ['/api/book-orders/options', { signal: expect.any(AbortSignal) }],
    ['/api/book-orders/options', { signal: expect.any(AbortSignal) }],
  ]);
});
