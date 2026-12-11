import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { BookReturnModal } from './BookReturnModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
});

function mockTableLayout() {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
}

const entry = {
  id: 'return-1', itemId: 'item-1', title: '교재 A', quantity: 1,
  refundAmount: '999999999999999999', returnFee: '0', status: 'CONFIRMED', createdAt: null,
};

it('reuses the request key after an interrupted save and preserves won precision', async () => {
  mockTableLayout();
  const key = '70fca435-b7d1-40d7-99e5-c4f978e21e3e';
  const createKey = vi.spyOn(crypto, 'randomUUID').mockReturnValue(key);
  vi.mocked(apiRequest).mockResolvedValueOnce([]).mockRejectedValueOnce(new Error('connection lost'))
    .mockResolvedValueOnce(entry);
  const onSaved = vi.fn();
  render(<BookReturnModal orderId="order-1" item={{ id: 'item-1', title: '교재 A', quantity: 3 }}
    canRegister canReadFinance onClose={vi.fn()} onSaved={onSaved} />);

  const quantity = screen.getByLabelText('반품 부수');
  await waitFor(() => expect(quantity).toBeEnabled());
  fireEvent.change(quantity, { target: { value: '1' } });
  fireEvent.change(screen.getByLabelText('환불액 (원)'), { target: { value: entry.refundAmount } });
  const submit = screen.getByRole('button', { name: '반품 등록' });
  fireEvent.click(submit);
  await screen.findByText('반품을 등록하지 못했습니다.');
  fireEvent.click(submit);

  expect(await screen.findByText('999,999,999,999,999,999')).toBeInTheDocument();
  expect(createKey).toHaveBeenCalledOnce();
  expect(onSaved).toHaveBeenCalledOnce();
  const posts = vi.mocked(apiRequest).mock.calls.filter(([, options]) => options?.method === 'POST');
  expect(posts).toHaveLength(2);
  expect(posts[0]).toEqual(posts[1]);
  expect(posts[0]?.[1]?.headers).toEqual({ 'Idempotency-Key': key });
  expect(JSON.parse(String(posts[0]?.[1]?.body))).toEqual({
    itemId: 'item-1', quantity: 1, refundAmount: entry.refundAmount, returnFee: '0',
  });
});

it('updates the remaining quantity after a concurrent return and keeps the draft', async () => {
  mockTableLayout();
  vi.spyOn(crypto, 'randomUUID').mockReturnValue('70fca435-b7d1-40d7-99e5-c4f978e21e3e');
  const cancelled = { ...entry, id: 'cancelled', quantity: 3, status: 'CANCELLED' };
  const request = vi.mocked(apiRequest);
  request.mockResolvedValueOnce([cancelled])
    .mockRejectedValueOnce(new ApiClientError(409, {
      code: 'BOOK_RETURN_QUANTITY_EXCEEDED', message: '누적 반품 수량이 주문 수량을 초과합니다.', fieldErrors: {}, requestId: '',
    }))
    .mockResolvedValueOnce([cancelled, { ...entry, quantity: 2 }]);
  render(<BookReturnModal orderId="order-1" item={{ id: 'item-1', title: '교재 A', quantity: 3 }}
    canRegister canReadFinance onClose={vi.fn()} onSaved={vi.fn()} />);

  expect(await screen.findByText('반품 가능 3부')).toBeInTheDocument();
  const quantity = screen.getByLabelText('반품 부수');
  fireEvent.change(quantity, { target: { value: '2' } });
  fireEvent.change(screen.getByLabelText('환불액 (원)'), { target: { value: '1000' } });
  const submit = screen.getByRole('button', { name: '반품 등록' });
  fireEvent.click(submit);

  expect(await screen.findByText('반품 가능 1부')).toBeInTheDocument();
  expect(quantity).toHaveDisplayValue('2');
  fireEvent.click(submit);
  expect(await screen.findByText('반품 부수를 1부부터 1부까지 입력해 주세요.')).toBeInTheDocument();
  expect(request.mock.calls.filter(([, options]) => options?.method === 'POST')).toHaveLength(1);
});

it('shows return history without finance columns or registration actions', async () => {
  mockTableLayout();
  vi.mocked(apiRequest).mockResolvedValueOnce([{ ...entry, refundAmount: null, returnFee: null }]);
  render(<BookReturnModal orderId="order-1" canRegister={false} canReadFinance={false} onClose={vi.fn()} onSaved={vi.fn()} />);

  expect(await screen.findByText('교재 A')).toBeInTheDocument();
  expect(screen.queryByText('환불액')).not.toBeInTheDocument();
  expect(screen.queryByText('반품비')).not.toBeInTheDocument();
  expect(screen.queryByRole('button', { name: '반품 등록' })).not.toBeInTheDocument();
});
