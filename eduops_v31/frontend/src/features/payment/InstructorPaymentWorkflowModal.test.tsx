import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { InstructorPaymentWorkflowModal } from './InstructorPaymentWorkflowModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
});

it('retries approval with the same key and the displayed version', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  const key = '70fca435-b7d1-40d7-99e5-c4f978e21e3e';
  const uuid = vi.spyOn(crypto, 'randomUUID').mockReturnValue(key);
  vi.mocked(apiRequest).mockRejectedValueOnce(new Error('connection lost')).mockResolvedValueOnce({ status: 'APPROVED', version: 4 });
  const onSaved = vi.fn();
  render(<InstructorPaymentWorkflowModal action="approve" canReadFinance
    payment={{ id: 'payment-1', version: 3, purpose: '가상 지급', payeeName: '가상 지급대상', paymentKind: null,
      note: null, baseFee: '100', materialFee: null, otherAmount: null, reimbursedAmount: null }}
    onClose={vi.fn()} onStale={vi.fn()} onSaved={onSaved} />);
  const approve = screen.getByRole('button', { name: '지급 승인' });
  fireEvent.click(approve);
  await screen.findByText('지급 상태를 변경하지 못했습니다.');
  fireEvent.click(approve);

  await waitFor(() => expect(onSaved).toHaveBeenCalledOnce());
  expect(uuid).toHaveBeenCalledOnce();
  const calls = vi.mocked(apiRequest).mock.calls;
  expect(calls).toHaveLength(2);
  expect(calls[0]).toEqual(calls[1]);
  expect(calls[0]?.[0]).toBe('/api/instructor-payments/payment-1/approve');
  expect(calls[0]?.[1]?.headers).toEqual({ 'Idempotency-Key': key });
  expect(JSON.parse(String(calls[0]?.[1]?.body))).toEqual({ version: 3 });
});
