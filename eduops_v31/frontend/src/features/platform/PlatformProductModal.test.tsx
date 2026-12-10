import { fireEvent, render, screen } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { PlatformProductModal } from './PlatformProductModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));
vi.mock('../../components/CommonDataGrid/CommonDataGrid', () => ({
  CommonDataGrid: ({ actions }: { actions: ReactNode }) => <>{actions}</>,
}));

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
});

it('reuses the product registration key when a save response is lost', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  const key = '70fca435-b7d1-40d7-99e5-c4f978e21e3e';
  const generate = vi.spyOn(crypto, 'randomUUID').mockReturnValue(key);
  vi.mocked(apiRequest).mockResolvedValueOnce({ rows: [], totalCount: 0 })
    .mockRejectedValueOnce(new Error('connection lost'))
    .mockResolvedValueOnce({ id: 'product-1' })
    .mockResolvedValueOnce({ rows: [], totalCount: 1 });
  const onChanged = vi.fn();
  render(<PlatformProductModal canCreate canUpdate onClose={vi.fn()} onChanged={onChanged} />);

  fireEvent.click(screen.getByRole('button', { name: '상품 등록' }));
  fireEvent.change(screen.getByLabelText('상품명'), { target: { value: '가상 상품' } });
  const save = screen.getByRole('button', { name: '저장' });
  fireEvent.click(save);
  await screen.findByText('상품을 저장하지 못했습니다.');
  fireEvent.click(save);
  await screen.findByRole('button', { name: '상품 등록' });
  await vi.waitFor(() => expect(onChanged).toHaveBeenCalledOnce());

  const posts = vi.mocked(apiRequest).mock.calls.filter(([, config]) => config?.method === 'POST');
  expect(posts).toHaveLength(2);
  expect(posts[0]).toEqual(posts[1]);
  expect(posts[0]?.[1]?.headers).toEqual({ 'Idempotency-Key': key });
  expect(generate).toHaveBeenCalledOnce();
});
