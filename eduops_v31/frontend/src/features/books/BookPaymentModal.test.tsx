import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { BookPaymentModal } from './BookPaymentModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
});

it('registers a payment with the selected order and reloads its history', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  const key = '70fca435-b7d1-40d7-99e5-c4f978e21e3e';
  vi.spyOn(crypto, 'randomUUID').mockReturnValue(key);
  const candidates = [{ id: 'order-1', label: '가상 도서 주문' }];
  vi.mocked(apiRequest).mockResolvedValueOnce({ entries: [], candidates })
    .mockResolvedValueOnce({ paymentId: 'payment-1' })
    .mockResolvedValueOnce({ candidates, entries: [{
      id: 'payment-1', paidAt: '2026-12-08T12:00:00+09:00', amount: '1000',
      allocated: '600', remaining: '400', allocatable: true,
    }] });
  render(<BookPaymentModal orderId="order-1" canUpdate onClose={vi.fn()} />);

  fireEvent.click(await screen.findByRole('button', { name: '묶음 결제 등록' }));
  fireEvent.change(screen.getByLabelText('결제 일시 (한국시간)'), { target: { value: '2026-12-08T12:00' } });
  fireEvent.change(screen.getByLabelText('총 결제액 (원)'), { target: { value: '1000' } });
  fireEvent.change(screen.getByLabelText('배분액 (원)'), { target: { value: '600' } });
  fireEvent.click(screen.getByRole('button', { name: '배분 저장' }));

  expect(await screen.findByText('결제 배분을 저장했습니다.')).toBeInTheDocument();
  await waitFor(() => expect(screen.getByText('400')).toBeInTheDocument());
  const post = vi.mocked(apiRequest).mock.calls.find(([, options]) => options?.method === 'POST');
  expect(post?.[0]).toBe('/api/book-payments');
  expect(post?.[1]?.headers).toEqual({ 'Idempotency-Key': key });
  expect(JSON.parse(String(post?.[1]?.body))).toEqual({
    amount: '1000', paidAt: '2026-12-08T12:00+09:00', allocations: [{ orderId: 'order-1', amount: '600' }],
  });
});

it('keeps the cancellation confirmation while retrying a failed history refresh', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  const key = '70fca435-b7d1-40d7-99e5-c4f978e21e3e';
  vi.spyOn(crypto, 'randomUUID').mockReturnValue(key);
  const candidates = [{ id: 'order-1', label: '가상 도서 주문' }];
  const payment = {
    id: 'payment-1', paidAt: '2026-12-08T12:00:00+09:00', amount: '1000',
    allocated: '600', remaining: '400', allocatable: true,
  };
  vi.mocked(apiRequest).mockResolvedValueOnce({ entries: [payment], candidates })
    .mockResolvedValueOnce({ paymentId: 'payment-1' })
    .mockRejectedValueOnce(new Error('History unavailable'))
    .mockResolvedValueOnce({ candidates, entries: [{
      ...payment, allocatable: false, reversedAt: payment.paidAt, reversalReason: '중복 등록',
    }] });
  render(<BookPaymentModal orderId="order-1" canUpdate onClose={vi.fn()} />);

  fireEvent.click(await screen.findByRole('button', { name: '취소' }));
  fireEvent.change(screen.getByLabelText('취소 사유'), { target: { value: '중복 등록' } });
  fireEvent.click(screen.getByRole('button', { name: '결제 취소 저장' }));

  expect(await screen.findByText('결제를 취소했습니다.')).toBeInTheDocument();
  const retry = await screen.findByRole('button', { name: '다시 시도' }, { timeout: 10000 });
  expect(screen.getByText(/아래 결제 이력은 마지막으로 조회한 내용입니다/)).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '취소' })).toBeDisabled();
  fireEvent.click(retry);

  expect(await screen.findByTitle('중복 등록')).toHaveTextContent('취소');
  expect(screen.queryByText(/아래 결제 이력은 마지막으로 조회한 내용입니다/)).not.toBeInTheDocument();
  expect(screen.getByText('결제를 취소했습니다.')).toBeInTheDocument();
  expect(screen.getByText('600')).toBeInTheDocument();
  const posts = vi.mocked(apiRequest).mock.calls.filter(([, options]) => options?.method === 'POST');
  expect(posts).toHaveLength(1);
  const [post] = posts;
  expect(post?.[0]).toBe('/api/book-payments/payment-1/reversals');
  expect(post?.[1]?.headers).toEqual({ 'Idempotency-Key': key });
  expect(JSON.parse(String(post?.[1]?.body))).toEqual({ reason: '중복 등록' });
});
