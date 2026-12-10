import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { BookOrderDraftModal } from './BookOrderDraftModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => vi.restoreAllMocks());

it('submits the displayed version and blocks another save after a stale response', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  vi.mocked(apiRequest).mockRejectedValueOnce(new ApiClientError(409, {
    code: 'BOOK_ORDER_STALE', message: '주문이 변경되었습니다.', fieldErrors: {}, requestId: 'test',
  }));
  const onStale = vi.fn();
  const onSaved = vi.fn();
  render(<BookOrderDraftModal
    draft={{ orderId: 'order-1', version: 7, orderDate: '2026-12-07', note: null }}
    onClose={vi.fn()} onSaved={onSaved} onStale={onStale}
  />);

  const save = screen.getByRole('button', { name: /저\s*장/ });
  fireEvent.click(save);

  await waitFor(() => expect(onStale).toHaveBeenCalledOnce());
  expect(apiRequest).toHaveBeenCalledWith('/api/book-orders/order-1', {
    method: 'PATCH',
    body: JSON.stringify({ version: 7, status: 'DRAFT', orderDate: '2026-12-07', note: null }),
  });
  expect(screen.getByText('주문이 변경되었습니다.')).toBeInTheDocument();
  expect(save).toBeDisabled();
  expect(onSaved).not.toHaveBeenCalled();
});
