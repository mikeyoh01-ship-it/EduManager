import { fireEvent, render, screen } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { BookOrderItemsModal } from './BookOrderItemsModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
});

it('retries loading the same order items and saves with the recovered version', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  const request = vi.mocked(apiRequest);
  request.mockRejectedValueOnce(new Error('Items unavailable'))
    .mockResolvedValueOnce({
      version: 5, items: [{ id: 'item-1', title: '가상 교재', quantity: 2, unitPrice: '100' }], books: [],
    })
    .mockResolvedValueOnce(undefined);
  const onSaved = vi.fn();
  render(<BookOrderItemsModal orderId="order-1" onClose={vi.fn()} onSaved={onSaved} onStale={vi.fn()} />);

  const error = await screen.findByText('주문 품목을 불러오지 못했습니다.');
  const save = screen.getByRole('button', { name: '저장' });
  expect(save).toBeDisabled();
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  expect(await screen.findByText('가상 교재')).toBeVisible();
  expect(error).not.toBeInTheDocument();
  fireEvent.click(save);
  await vi.waitFor(() => expect(onSaved).toHaveBeenCalledOnce());

  const endpoint = '/api/book-orders/order-1/items';
  expect(request.mock.calls.slice(0, 2)).toEqual([
    [endpoint, { signal: expect.any(AbortSignal) }], [endpoint, { signal: expect.any(AbortSignal) }],
  ]);
  expect(request).toHaveBeenLastCalledWith(endpoint, {
    method: 'PATCH', body: JSON.stringify({ version: 5, items: [{ id: 'item-1', quantity: 2, unitPrice: '100' }] }),
  });
});

it('submits an empty draft with its version and blocks resubmission after a conflict', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  vi.mocked(apiRequest).mockResolvedValueOnce({
    version: 4, items: [{ id: 'item-1', title: '가상 교재', quantity: 1, unitPrice: '100' }], books: [],
  }).mockRejectedValueOnce(new ApiClientError(409, {
    code: 'BOOK_ORDER_STALE', message: '다른 사용자가 주문을 수정했습니다.', requestId: '', fieldErrors: {},
  }));
  const onStale = vi.fn();
  render(<BookOrderItemsModal orderId="order-1" onClose={vi.fn()} onSaved={vi.fn()} onStale={onStale} />);

  expect(await screen.findByText('가상 교재')).toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: '품목 제거' }));
  const save = screen.getByRole('button', { name: '저장' });
  fireEvent.click(save);

  expect(await screen.findByText('다른 사용자가 주문을 수정했습니다.')).toBeInTheDocument();
  expect(save).toBeDisabled();
  expect(onStale).toHaveBeenCalledOnce();
  const patch = vi.mocked(apiRequest).mock.calls.find(([, options]) => options?.method === 'PATCH');
  expect(patch?.[0]).toBe('/api/book-orders/order-1/items');
  expect(JSON.parse(String(patch?.[1]?.body))).toEqual({ version: 4, items: [] });
});
