import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { InstructorPaymentReviewModal } from './InstructorPaymentReviewModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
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
