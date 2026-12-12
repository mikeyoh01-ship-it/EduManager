import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { InstructorPaymentWorkflowModal } from './InstructorPaymentWorkflowModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

beforeEach(() => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
});

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
});

const payment = {
  id: 'payment-1', version: 3, purpose: '가상 지급', payeeName: '가상 지급대상', paymentKind: null,
  note: null, baseFee: '100', materialFee: null, otherAmount: null, reimbursedAmount: null,
  netExpected: '100', sourceNet: '100.0000', actualPaid: null,
};

it.each([
  { sourceNet: '100.0001', actualPaid: null, difference: '예정 대비 +0.0001원' },
  { sourceNet: null, actualPaid: '0', difference: '예정 대비 -100원' },
])('blocks approval and shows $difference before sending a request', async ({ sourceNet, actualPaid, difference }) => {
  render(<InstructorPaymentWorkflowModal action="approve" canReadFinance
    payment={{ ...payment, sourceNet, actualPaid }} onClose={vi.fn()} onStale={vi.fn()} onSaved={vi.fn()} />);
  await waitFor(() => expect(screen.getByText(difference)).toBeVisible());
  const approve = screen.getByRole('button', { name: '지급 승인' });
  expect(approve).toBeDisabled();
  fireEvent.click(approve);
  expect(apiRequest).not.toHaveBeenCalled();
});

it('requires a confirmed expected amount even without comparison data', async () => {
  render(<InstructorPaymentWorkflowModal action="approve" canReadFinance
    payment={{ ...payment, netExpected: null, sourceNet: null }} onClose={vi.fn()} onStale={vi.fn()} onSaved={vi.fn()} />);
  await waitFor(() => expect(screen.getByText('세무 검토에서 실지급 예정액을 먼저 확정해 주세요.')).toBeVisible());
  expect(screen.getByRole('button', { name: '지급 승인' })).toBeDisabled();
});

it('hides approval amounts and blocks submission when finance access is lost', () => {
  render(<InstructorPaymentWorkflowModal action="approve" canReadFinance={false}
    payment={payment} onClose={vi.fn()} onStale={vi.fn()} onSaved={vi.fn()} />);
  expect(screen.queryByText(/100/)).not.toBeInTheDocument();
  expect(screen.getByRole('button', { name: '지급 승인' })).toBeDisabled();
});

it.each(['INSTRUCTOR_PAYMENT_SOURCE_NET_MISMATCH', 'INSTRUCTOR_PAYMENT_ACTUAL_PAID_MISMATCH'])(
  'refreshes the list and prevents repeated approvals after %s', async (code) => {
    const onStale = vi.fn();
    vi.mocked(apiRequest).mockRejectedValueOnce(new ApiClientError(409, {
      code, message: '지급 금액이 다릅니다.', fieldErrors: {}, requestId: '',
    }));
    render(<InstructorPaymentWorkflowModal action="approve" canReadFinance
      payment={payment} onClose={vi.fn()} onStale={onStale} onSaved={vi.fn()} />);
    const approve = screen.getByRole('button', { name: '지급 승인' });
    fireEvent.click(approve);
    await waitFor(() => expect(screen.getByText('지급 금액이 다릅니다.')).toBeVisible());
    expect(onStale).toHaveBeenCalledOnce();
    expect(approve).toBeDisabled();
  });

it('retries approval with the same key and the displayed version', async () => {
  const key = '70fca435-b7d1-40d7-99e5-c4f978e21e3e';
  const uuid = vi.spyOn(crypto, 'randomUUID').mockReturnValue(key);
  vi.mocked(apiRequest).mockRejectedValueOnce(new Error('connection lost')).mockResolvedValueOnce({ status: 'APPROVED', version: 4 });
  const onSaved = vi.fn();
  render(<InstructorPaymentWorkflowModal action="approve" canReadFinance
    payment={payment}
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
