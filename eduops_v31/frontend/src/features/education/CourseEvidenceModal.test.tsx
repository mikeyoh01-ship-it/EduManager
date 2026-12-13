import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { CourseEvidenceModal } from './CourseEvidenceModal';

vi.mock('../../api/client', async (load) => ({
  ...await load<typeof import('../../api/client')>(), apiRequest: vi.fn(),
}));
const request = vi.mocked(apiRequest);
const row = { id: 'a1', originalName: '수료.png', sizeBytes: 1120, createdAt: '2026-01-01T15:30:00Z' };
const props = { runId: 'r1', courseName: '교육', onClose: vi.fn() };
afterEach(() => { request.mockReset(); vi.restoreAllMocks(); vi.unstubAllGlobals(); });

it('keeps evidence metadata read only without action permissions', async () => {
  request.mockResolvedValueOnce([row]);
  render(<CourseEvidenceModal {...props} canUpload={false} canDownload={false} />);
  await screen.findByText(row.originalName);
  expect(screen.queryByText('다운로드')).toBeNull();
  expect(screen.queryByLabelText('증빙 파일')).toBeNull();
  expect(request.mock.calls[0][0]).toBe('/api/attachments?courseRunId=r1');
});

it('rejects unsupported files and retries the same upload without duplicating it', async () => {
  request.mockResolvedValueOnce([]).mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce(undefined).mockResolvedValueOnce([row]);
  render(<CourseEvidenceModal {...props} canUpload canDownload={false} />);
  await screen.findByText('등록된 증빙이 없습니다.');
  const input = screen.getByLabelText('증빙 파일');
  fireEvent.change(input, { target: { files: [new File(['test'], 'test.txt')] } });
  expect(screen.getByText('증빙 등록').closest('button')).toBeDisabled();
  const file = new File(['test'], row.originalName, { type: 'image/png' });
  fireEvent.change(input, { target: { files: [file] } });
  fireEvent.click(screen.getByText('증빙 등록'));
  await screen.findByText(/등록 결과를 확인하지 못했습니다/);
  fireEvent.click(screen.getByText('증빙 등록'));
  await screen.findByText(row.originalName);
  const options = request.mock.calls[1][1]!;
  expect(options.method).toBe('POST');
  expect(new Headers(options.headers).get('Idempotency-Key')).toBeTruthy();
  expect(request.mock.calls[2][1]?.headers).toEqual(options.headers);
  expect((options.body as FormData).get('courseRunId')).toBe('r1');
  expect((options.body as FormData).get('file')).toBe(file);
});

it('fetches the selected file without caching and uses the original name', async () => {
  const blob = new Blob(['test']);
  request.mockResolvedValueOnce([row]).mockResolvedValueOnce(blob);
  const create = vi.fn(() => 'blob:fixture');
  vi.stubGlobal('URL', class extends URL { static createObjectURL = create; static revokeObjectURL = vi.fn(); });
  let name = '';
  vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
    name = this.download;
  });
  render(<CourseEvidenceModal {...props} canUpload={false} canDownload />);
  fireEvent.click(await screen.findByText('다운로드'));
  await waitFor(() => expect(name).toBe(row.originalName));
  expect(create).toHaveBeenCalledWith(blob);
  expect(request.mock.calls[1][0]).toBe('/api/attachments/a1/download');
  expect(request.mock.calls[1][1]?.cache).toBe('no-store');
});
