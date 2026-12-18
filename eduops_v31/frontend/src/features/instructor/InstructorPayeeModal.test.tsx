import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { InstructorPayeeModal } from './InstructorPayeeModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

it('retries the submitted payee search in the open dialog', async () => {
  const request = vi.mocked(apiRequest);
  request.mockResolvedValueOnce({ version: 1, linked: [], candidates: [] })
    .mockRejectedValueOnce(new Error('Search unavailable'))
    .mockResolvedValueOnce({
      version: 2, linked: [], candidates: [{ id: 'payee-1', name: '테스트 지급대상', type: 'PERSON', active: true }],
    });
  render(<InstructorPayeeModal id="instructor-1" name="테스트 강사" canUpdate onClose={vi.fn()} onChanged={vi.fn()} />);
  const search = screen.getByRole('searchbox', { name: '지급대상 검색' });
  await waitFor(() => expect(search).toBeVisible(), { timeout: 5000 });
  fireEvent.change(search, { target: { value: '테스트' } });
  fireEvent.click(screen.getByRole('button', { name: '검색' }));

  await waitFor(() => expect(screen.getByText('지급대상을 불러오지 못했습니다.')).toBeVisible());
  expect(screen.getByText('검색 결과를 확인할 수 없습니다.')).toBeVisible();
  fireEvent.change(search, { target: { value: '미제출 검색어' } });
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  expect(await screen.findByText('테스트 지급대상')).toBeVisible();
  expect(screen.getByRole('button', { name: '연결' })).toBeEnabled();
  expect(screen.queryByText('지급대상을 불러오지 못했습니다.')).not.toBeInTheDocument();
  expect(request).toHaveBeenCalledTimes(3);
  expect(request.mock.calls[2][0]).toBe(request.mock.calls[1][0]);
});
