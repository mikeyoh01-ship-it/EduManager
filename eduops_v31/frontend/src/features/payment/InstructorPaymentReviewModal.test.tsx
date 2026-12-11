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
