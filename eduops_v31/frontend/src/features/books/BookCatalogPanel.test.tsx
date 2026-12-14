import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { BookCatalogPanel } from './BookCatalogPanel';

vi.mock('../../api/client', async (load) => ({
  ...await load<typeof import('../../api/client')>(), apiRequest: vi.fn(),
}));

const request = vi.mocked(apiRequest);
afterEach(() => request.mockReset());

it('registers a book with an exact price and retries the same identifier', async () => {
  const name = '가상 교재';
  request.mockResolvedValueOnce({ rows: [], totalCount: 0 }).mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce(undefined).mockResolvedValueOnce({ totalCount: 2, rows: [
      { id: 'b1', name, listPrice: '123456789012345678', active: true, version: 0 },
      { id: 'b2', name: '무료', listPrice: '0', active: true, version: 0 },
    ] });
  render(<BookCatalogPanel kind="BOOK" />);
  await screen.findByText('조회된 항목이 없습니다.');
  fireEvent.click(screen.getByText('도서 등록'));
  for (const [label, value] of [['도서명', name], ['판본', '초판'], ['ISBN', '9780306406157'], ['정가 (원)', '123456789012345678']]) {
    fireEvent.change(screen.getByLabelText(label), { target: { value } });
  }
  fireEvent.click(screen.getByText('도서 저장'));
  await screen.findByText(/저장 결과를 확인하지 못했습니다/);
  fireEvent.click(screen.getByText('도서 저장'));
  await screen.findByText('123,456,789,012,345,678');
  expect(screen.getByText('0')).toBeInTheDocument();
  expect(request.mock.calls[1][0]).toMatch(/^\/api\/book-catalog\/BOOK\/[\da-f-]{36}$/);
  expect(request.mock.calls[2][0]).toEqual(request.mock.calls[1][0]);
  expect(JSON.parse(String(request.mock.calls[2][1]?.body))).toEqual({
    name, edition: '초판', isbn: '9780306406157', listPrice: '123456789012345678', active: true,
  });
  expect(request.mock.calls[3][0]).toContain(encodeURIComponent(name).replace('%20', '+'));
});

it('submits supplier deactivation with version and reloads a conflicting change', async () => {
  const row = { id: 's1', name: '공급처 A', contact: 'test@example.invalid', active: true, version: 3 };
  request.mockResolvedValueOnce({ rows: [row], totalCount: 1 })
    .mockRejectedValueOnce(new ApiClientError(409, { code: 'CATALOG_STALE', message: '다시 조회하세요.', requestId: '', fieldErrors: {} }))
    .mockResolvedValueOnce({ rows: [{ ...row, name: '변경된 공급처', version: 4 }], totalCount: 1 });
  render(<BookCatalogPanel kind="SUPPLIER" />);
  fireEvent.click(await screen.findByLabelText('공급처 A 수정'));
  expect(screen.queryByLabelText('ISBN')).toBeNull();
  fireEvent.click(screen.getByRole('switch'));
  fireEvent.click(screen.getByText('공급처 저장'));
  await screen.findByText('다시 조회하세요.');
  expect(screen.getByText('공급처 저장').closest('button')).toBeDisabled();
  expect(request.mock.calls[1][0]).toBe('/api/book-catalog/SUPPLIER/s1');
  expect(JSON.parse(String(request.mock.calls[1][1]?.body))).toEqual({
    name: row.name, contact: row.contact, active: false, version: 3,
  });
  fireEvent.click(screen.getByText('닫고 다시 조회'));
  await screen.findByText('변경된 공급처');
});

it('retries a failed catalog lookup with the submitted keyword', async () => {
  request.mockResolvedValueOnce({ rows: [], totalCount: 0 }).mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce({ rows: [], totalCount: 0 });
  render(<BookCatalogPanel kind="SUPPLIER" />);
  await screen.findByText('조회된 항목이 없습니다.');
  fireEvent.change(screen.getByLabelText('공급처 검색'), { target: { value: 'Demo' } });
  fireEvent.click(screen.getByText(/^조\s*회$/));
  fireEvent.click(await screen.findByText('다시 조회'));
  await waitFor(() => expect(request).toHaveBeenCalledTimes(3));
  expect(request.mock.calls[2][0]).toBe('/api/book-catalog/SUPPLIER?page=1&keyword=Demo');
});
