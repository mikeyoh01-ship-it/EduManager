import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { InstructorPaymentReviewModal } from './InstructorPaymentReviewModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
});

async function openTaxReview(overrides: Record<string, string | null>) {
  const result = {
    taxMode: 'PERSON_33', taxRuleVersion: 'fixture-rule', evidenceRef: 'fixture-evidence',
    withholdingBase: '100000', grossAmount: '100000', incomeTax: '3000', localTax: '300',
    netExpected: '96700', ...overrides,
  };
  vi.mocked(apiRequest).mockResolvedValueOnce({ version: 7, approvedRuleVersions: ['fixture-rule'], result })
    .mockResolvedValueOnce(undefined);
  const onSaved = vi.fn();
  render(<InstructorPaymentReviewModal paymentId="fixture-payment" mode="tax"
    onClose={vi.fn()} onSaved={onSaved} onStale={vi.fn()} />);
  await screen.findByDisplayValue('fixture-evidence');
  const save = screen.getByRole('button', { name: '저장' });
  await waitFor(() => expect(save).toBeEnabled());
  return { save, onSaved };
}

// Mirror the integration fixtures. These are reviewed inputs, not tax calculation rules.
it.each([
  ['PERSON_33', '1000000', '30000', '3000', null, '0', '1000000', '967000'],
  ['PERSON_88', '1000000', '80000', '8000', null, '0', '1000000', '912000'],
  ['VAT_EXTRA', '0', '0', '0', '1000000', '100000', '1100000', '1100000'],
  ['VAT_INCLUDED', '0', '0', '0', '909091', '90909', '1000000', '1000000'],
  ['EXEMPT', '0', '0', '0', null, '0', '1000000', '1000000'],
  ['VAT_EXTRA', '0', '0', '0', '1000000', '100000', '1115000', '1115000'],
  ['PERSON_33', '1000333', '30009', '3000', null, '0', '1000333', '967324'],
  ['PERSON_33', '1000334', '30010', '3001', null, '0', '1000334', '967323'],
  ['PERSON_33', '1000000', '30000', '3000', null, '0', '1000334', '967334'],
])('preserves reviewed won amounts for %s (case %#)', async (
  taxMode, withholdingBase, incomeTax, localTax, supplyAmount, vatAmount, grossAmount, netExpected,
) => {
  const amounts = { taxMode, withholdingBase, incomeTax, localTax, supplyAmount, vatAmount, grossAmount, netExpected };
  const { save, onSaved } = await openTaxReview(amounts);
  fireEvent.click(save);
  await waitFor(() => expect(onSaved).toHaveBeenCalledOnce());
  const [url, options] = vi.mocked(apiRequest).mock.calls[1];
  expect(url).toBe('/api/instructor-payments/fixture-payment/review-result');
  expect(options?.method).toBe('PATCH');
  expect(JSON.parse(String(options?.body))).toMatchObject({
    ...amounts, version: 7, taxRuleVersion: 'fixture-rule', evidenceRef: 'fixture-evidence',
  });
});

it('rejects a one-won difference in an 18-digit payment and accepts the corrected tax', async () => {
  const { save, onSaved } = await openTaxReview({
    grossAmount: '999999999999999999', netExpected: '999999999999996698',
  });
  fireEvent.click(save);
  const error = await screen.findByText('총지급액에서 소득세와 지방소득세를 뺀 금액은 999,999,999,999,996,699원입니다.',
    {}, { timeout: 5000 });
  expect(apiRequest).toHaveBeenCalledTimes(1);
  fireEvent.change(screen.getByLabelText('지방소득세 (원)'), { target: { value: '301' } });
  await waitFor(() => expect(error).not.toBeInTheDocument(), { timeout: 5000 });
  fireEvent.click(save);
  await waitFor(() => expect(onSaved).toHaveBeenCalledOnce());
  expect(JSON.parse(String(vi.mocked(apiRequest).mock.calls[1][1]?.body))).toMatchObject({
    localTax: '301', netExpected: '999999999999996698', version: 7,
  });
});

it('keeps fractional tax visible after blur and requires explicit correction before saving', async () => {
  const { save, onSaved } = await openTaxReview({});
  const tax = screen.getByLabelText('지방소득세 (원)');
  fireEvent.focus(tax);
  fireEvent.change(tax, { target: { value: '300.4' } });
  fireEvent.blur(tax);
  expect(tax).toHaveDisplayValue('300.4');
  fireEvent.click(save);
  expect(await screen.findByText('원 단위로 숫자만 18자리까지 입력하세요.', {}, { timeout: 5000 })).toBeVisible();
  expect(apiRequest).toHaveBeenCalledTimes(1);
  fireEvent.change(tax, { target: { value: '300' } });
  fireEvent.click(save);
  await waitFor(() => expect(onSaved).toHaveBeenCalledOnce());
});

it('rejects negative, overlong and zero payment inputs without clamping them', async () => {
  const { save, onSaved } = await openTaxReview({});
  const base = screen.getByLabelText('과세대상 (원)');
  const income = screen.getByLabelText('소득세 (원)');
  const gross = screen.getByLabelText('총지급액 (원)');
  fireEvent.change(base, { target: { value: '1000000000000000000' } });
  fireEvent.change(income, { target: { value: '-1' } });
  fireEvent.change(gross, { target: { value: '0' } });
  fireEvent.click(save);
  expect(await screen.findByText('1원 이상 입력하세요.', {}, { timeout: 5000 })).toBeVisible();
  expect(screen.getAllByText('원 단위로 숫자만 18자리까지 입력하세요.')).toHaveLength(2);
  expect(base).toHaveDisplayValue('1000000000000000000');
  expect(income).toHaveDisplayValue('-1');
  expect(gross).toHaveDisplayValue('0');
  expect(apiRequest).toHaveBeenCalledTimes(1);
  expect(onSaved).not.toHaveBeenCalled();
});

it.each(['VAT_EXTRA', 'VAT_INCLUDED'])('requires both amounts for %s and accepts explicit zero VAT', async (taxMode) => {
  const { save, onSaved } = await openTaxReview({ taxMode, supplyAmount: null, vatAmount: null });
  fireEvent.click(save);
  await waitFor(() => {
    expect(screen.getByText('공급가액을 입력하세요.')).toBeVisible();
    expect(screen.getByText('VAT 금액을 입력하세요.')).toBeVisible();
  }, { timeout: 5000 });
  expect(apiRequest).toHaveBeenCalledTimes(1);
  fireEvent.change(screen.getByLabelText('공급가액 (원)'), { target: { value: '100000' } });
  fireEvent.change(screen.getByLabelText('VAT (원)'), { target: { value: '0' } });
  fireEvent.click(save);
  await waitFor(() => expect(onSaved).toHaveBeenCalledOnce());
});

it('loads the current linked account after a conflict and waits for a new save', async () => {
  const request = vi.mocked(apiRequest);
  const first = { id: 'account-1', revisionNo: 1 };
  const second = { id: 'account-2', revisionNo: 2 };
  request.mockResolvedValueOnce({ version: 4, selectedId: first.id, versions: [first, second] })
    .mockRejectedValueOnce(new ApiClientError(409, {
      code: 'INSTRUCTOR_PAYMENT_STALE', message: '지급 상태나 버전이 변경되었습니다.', fieldErrors: {}, requestId: '',
    }))
    .mockResolvedValueOnce({ version: 5, selectedId: second.id, versions: [first, second] })
    .mockResolvedValueOnce(undefined);
  const onStale = vi.fn();
  const onSaved = vi.fn();
  render(<InstructorPaymentReviewModal paymentId="fixture-payment" mode="account"
    onClose={vi.fn()} onSaved={onSaved} onStale={onStale} />);

  expect(await screen.findByText('버전 1')).toBeInTheDocument();
  const save = screen.getByRole('button', { name: '저장' });
  fireEvent.click(save);
  const reload = await screen.findByRole('button', { name: '최신 정보 불러오기' });
  expect(save).toBeDisabled();
  expect(onStale).toHaveBeenCalledOnce();
  fireEvent.click(reload);

  expect(await screen.findByText('버전 2')).toBeInTheDocument();
  expect(onSaved).not.toHaveBeenCalled();
  const writes = () => request.mock.calls.filter(([, options]) => options?.method === 'PATCH');
  expect(writes()).toHaveLength(1);
  fireEvent.click(save);
  await waitFor(() => expect(onSaved).toHaveBeenCalledOnce());
  expect(writes().map(([, options]) => JSON.parse(String(options?.body)))).toEqual([
    { accountVersionId: first.id, version: 4 }, { accountVersionId: second.id, version: 5 },
  ]);
});

it.each([
  { mode: 'account' as const, resource: 'account-versions',
    editor: { version: 4, selectedId: 'fixture-account', versions: [{ id: 'fixture-account', revisionNo: 2 }] } },
  { mode: 'tax' as const, resource: 'review-result',
    editor: { version: 4, approvedRuleVersions: ['fixture-rule'] } },
])('recovers the $mode review without submitting a change', async ({ mode, resource, editor }) => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  const request = vi.mocked(apiRequest);
  request.mockRejectedValueOnce(new Error('Review unavailable')).mockResolvedValueOnce(editor);
  const onSaved = vi.fn();
  render(<InstructorPaymentReviewModal paymentId="fixture-payment" mode={mode}
    onClose={vi.fn()} onSaved={onSaved} onStale={vi.fn()} />);

  const error = await screen.findByText('지급 검토 정보를 불러오지 못했습니다.');
  const save = screen.getByRole('button', { name: '저장' });
  expect(save).toBeDisabled();
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  await waitFor(() => expect(save).toBeEnabled());
  expect(error).not.toBeInTheDocument();
  expect(onSaved).not.toHaveBeenCalled();
  const path = `/api/instructor-payments/fixture-payment/${resource}`;
  expect(request.mock.calls).toEqual([
    [path, { signal: expect.any(AbortSignal) }], [path, { signal: expect.any(AbortSignal) }],
  ]);
});
