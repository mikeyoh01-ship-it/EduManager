import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { BookShipmentModal } from './BookShipmentModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
});

it('retries shipment history and restores registration inside the open dialog', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  vi.mocked(apiRequest).mockRejectedValueOnce(new Error('History unavailable'))
    .mockResolvedValueOnce([{ id: 'shipment-1', shippedAt: '2026-12-07T15:00:00', status: 'SHIPPED' }]);
  const onClose = vi.fn();
  render(<BookShipmentModal orderId="order-1" canRegister onClose={onClose} onSaved={vi.fn()} />);

  const error = await screen.findByText('출고 이력을 불러오지 못했습니다.');
  const submit = screen.getByRole('button', { name: '출고 등록' });
  expect(screen.getByText('출고 이력을 확인할 수 없습니다.')).toBeInTheDocument();
  expect(screen.queryByText('등록된 출고 기록이 없습니다.')).not.toBeInTheDocument();
  expect(submit).toBeDisabled();
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  expect(await screen.findByText('2026-12-07 15:00')).toBeVisible();
  expect(submit).toBeEnabled();
  expect(error).not.toBeInTheDocument();
  expect(onClose).not.toHaveBeenCalled();
  expect(vi.mocked(apiRequest).mock.calls.map(([url]) => url)).toEqual([
    '/api/book-orders/order-1/shipments', '/api/book-orders/order-1/shipments',
  ]);
});

it('reuses the registration key after an interrupted save and adds the returned shipment', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  const key = '70fca435-b7d1-40d7-99e5-c4f978e21e3e';
  const createKey = vi.spyOn(crypto, 'randomUUID').mockReturnValue(key);
  vi.mocked(apiRequest).mockResolvedValueOnce([]).mockRejectedValueOnce(new Error('connection lost'))
    .mockResolvedValueOnce({ id: 'shipment-1', shippedAt: '2026-12-07T15:00:00', status: 'SHIPPED' });
  const onSaved = vi.fn();
  render(<BookShipmentModal orderId="order-1" canRegister onClose={vi.fn()} onSaved={onSaved} />);

  const time = screen.getByLabelText('출고 일시 (한국시간)');
  await waitFor(() => expect(time).toBeEnabled());
  fireEvent.change(time, { target: { value: '2026-12-07T15:00' } });
  const submit = screen.getByRole('button', { name: '출고 등록' });
  fireEvent.click(submit);
  await screen.findByText('출고를 등록하지 못했습니다.');

  fireEvent.click(submit);
  expect(await screen.findByText('2026-12-07 15:00')).toBeInTheDocument();
  expect(createKey).toHaveBeenCalledOnce();
  const posts = vi.mocked(apiRequest).mock.calls.filter(([, options]) => options?.method === 'POST');
  expect(posts).toHaveLength(2);
  expect(posts[0]).toEqual(posts[1]);
  expect(posts[0]?.[1]?.headers).toEqual({ 'Idempotency-Key': key });
  expect(onSaved).toHaveBeenCalledOnce();
});
