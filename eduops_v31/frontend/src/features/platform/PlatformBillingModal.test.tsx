import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { PlatformBillingModal } from './PlatformBillingModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
});

it('registers the payment against the selected invoice and reloads the remaining balance', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  const key = '70fca435-b7d1-40d7-99e5-c4f978e21e3e';
  vi.spyOn(crypto, 'randomUUID').mockReturnValue(key);
  const invoice = { id: 'invoice-1', invoiceNo: '가상-청구-01', amount: '1000', allocated: '0', status: 'CONFIRMED' };
  const ledger = {
    organizationName: '가상 기관', serviceName: '가상 서비스', contractAmount: '999999999999999999',
    billed: '1000', received: '0', receivable: '1000', invoices: [invoice], receipts: [],
  };
  vi.mocked(apiRequest).mockResolvedValueOnce(ledger).mockResolvedValueOnce({ id: 'receipt-1' })
    .mockResolvedValueOnce({ ...ledger, received: '600', receivable: '400', invoices: [{ ...invoice, allocated: '600' }] });
  render(<PlatformBillingModal contractId="contract-1" canRegister onClose={vi.fn()} />);

  expect(await screen.findByText('999,999,999,999,999,999원')).toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: '입금 등록' }));
  fireEvent.change(screen.getByLabelText('입금 일시 (한국시간)'), { target: { value: '2026-01-05T12:00' } });
  fireEvent.change(screen.getByLabelText('입금액 (원)'), { target: { value: '600' } });
  fireEvent.click(screen.getByRole('button', { name: '저장' }));

  await waitFor(() => expect(screen.getAllByText('400원')).toHaveLength(2));
  const post = vi.mocked(apiRequest).mock.calls.find(([, options]) => options?.method === 'POST');
  expect(post?.[0]).toBe('/api/platform-contracts/contract-1/billing/invoices/invoice-1/receipts');
  expect(post?.[1]?.headers).toEqual({ 'Idempotency-Key': key });
  expect(JSON.parse(String(post?.[1]?.body))).toEqual({ amount: '600', receivedAt: '2026-01-05T12:00+09:00' });
});

it('cancels a receipt with a reason and reloads the restored balance', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  vi.spyOn(crypto, 'randomUUID').mockReturnValue('70fca435-b7d1-40d7-99e5-c4f978e21e3e');
  const invoice = { id: 'invoice-1', invoiceNo: '가상-청구-01', amount: '1000', allocated: '600', status: 'CONFIRMED' };
  const receipt = { id: 'receipt-1', invoiceId: 'invoice-1', receivedAt: '2026-01-05T12:00:00+09:00',
    allocated: '600', effective: true, adjustable: true, status: 'CONFIRMED' };
  const ledger = { organizationName: '가상 기관', serviceName: '가상 서비스', contractAmount: '1000',
    billed: '1000', received: '600', receivable: '400', invoices: [invoice], receipts: [receipt] };
  vi.mocked(apiRequest).mockResolvedValueOnce(ledger).mockResolvedValueOnce({ id: 'receipt-1' })
    .mockResolvedValueOnce({ ...ledger, received: '0', receivable: '1000',
      invoices: [{ ...invoice, allocated: '0' }],
      receipts: [{ ...receipt, effective: false, adjustable: false, adjustmentReason: '가상 취소' }] });
  render(<PlatformBillingModal contractId="contract-1" canRegister={false} canAdjust onClose={vi.fn()} />);

  fireEvent.click(await screen.findByRole('button', { name: '입금 취소' }));
  fireEvent.change(screen.getByLabelText('취소 사유'), { target: { value: '가상 취소' } });
  fireEvent.click(screen.getByRole('button', { name: '취소 저장' }));

  expect(await screen.findByTitle('가상 취소')).toHaveTextContent('취소');
  expect(screen.getByText('600원')).toBeInTheDocument();
  const post = vi.mocked(apiRequest).mock.calls.find(([, options]) => options?.method === 'POST');
  expect(post?.[0]).toBe('/api/platform-contracts/contract-1/billing/receipts/receipt-1/adjustments');
  expect(JSON.parse(String(post?.[1]?.body))).toEqual({ reason: '가상 취소' });
});
