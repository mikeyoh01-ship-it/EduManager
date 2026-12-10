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
