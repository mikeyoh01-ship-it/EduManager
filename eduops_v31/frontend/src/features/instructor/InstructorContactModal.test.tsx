import { fireEvent, render, screen } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { InstructorContactModal } from './InstructorContactModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
});

it('retries the contact request without caching and saves with the recovered version', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  const request = vi.mocked(apiRequest);
  request.mockRejectedValueOnce(new Error('Contact unavailable'))
    .mockResolvedValueOnce({ phone: null, email: 'fixture@example.test', version: 4 })
    .mockResolvedValueOnce(undefined);
  const onSaved = vi.fn();
  render(<InstructorContactModal id="instructor-1" name="가상 강사" canUpdate onClose={vi.fn()} onSaved={onSaved} />);

  const error = await screen.findByText('연락처를 불러오지 못했습니다.');
  const save = screen.getByRole('button', { name: '저장' });
  expect(save).toBeDisabled();
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  const email = await screen.findByDisplayValue('fixture@example.test');
  expect(error).not.toBeInTheDocument();
  expect(save).toBeEnabled();
  fireEvent.change(email, { target: { value: 'updated@example.test' } });
  fireEvent.click(save);
  await vi.waitFor(() => expect(onSaved).toHaveBeenCalledOnce());

  const path = '/api/instructors/instructor-1/contact';
  expect(request.mock.calls.slice(0, 2)).toEqual([
    [path, { signal: expect.any(AbortSignal), cache: 'no-store' }],
    [path, { signal: expect.any(AbortSignal), cache: 'no-store' }],
  ]);
  expect(request).toHaveBeenLastCalledWith(path, {
    method: 'PATCH', cache: 'no-store',
    body: JSON.stringify({ version: 4, phone: null, email: 'updated@example.test' }),
  });
});
