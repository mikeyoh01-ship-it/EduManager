import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { ConfigProvider } from 'antd';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { InstructorPaymentDraftModal } from './InstructorPaymentDraftModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => {
  vi.mocked(apiRequest).mockReset();
  vi.restoreAllMocks();
});

it('retries each failed lookup and preserves the draft when reloading payees', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
  const request = vi.mocked(apiRequest);
  request.mockRejectedValueOnce(new Error('Runs unavailable'))
    .mockResolvedValueOnce([{ id: 'run-1', organizationName: '가상 기관', courseName: '가상 과정', businessYear: 2026 }])
    .mockRejectedValueOnce(new Error('Payees unavailable'))
    .mockResolvedValueOnce([{ id: 'payee-1', name: '가상 지급대상' }]);
  render(
    <ConfigProvider theme={{ token: { motion: false } }}>
      <InstructorPaymentDraftModal canReadFinance={false} onClose={vi.fn()} onSaved={vi.fn()} />
    </ConfigProvider>,
  );

  fireEvent.click(await screen.findByRole('button', { name: '교육 목록 다시 조회' }));
  const purpose = screen.getByRole('textbox', { name: '지급사유' });
  await waitFor(() => expect(purpose).toBeEnabled());
  fireEvent.change(purpose, { target: { value: '수업 진행' } });
  fireEvent.mouseDown(screen.getByRole('combobox', { name: '교육' }));
  fireEvent.click(await screen.findByText('2026 · 가상 기관 · 가상 과정'));

  const retry = await screen.findByRole('button', { name: '지급대상 다시 조회' });
  expect(screen.getByRole('button', { name: '초안 저장' })).toBeDisabled();
  fireEvent.click(retry);
  const payee = screen.getByRole('combobox', { name: '지급대상' });
  await waitFor(() => expect(payee).toBeEnabled());
  fireEvent.mouseDown(payee);
  fireEvent.click(await screen.findByText('가상 지급대상'));
  expect(screen.getAllByTitle('가상 지급대상').some((element) => element.matches('span.ant-select-selection-item'))).toBe(true);

  expect(purpose).toHaveValue('수업 진행');
  expect(screen.queryByText('지급대상을 불러오지 못했습니다.')).toBeNull();
  expect(request.mock.calls.map(([url]) => url)).toEqual([
    '/api/instructor-payments/options/runs', '/api/instructor-payments/options/runs',
    '/api/instructor-payments/options/payees?runId=run-1', '/api/instructor-payments/options/payees?runId=run-1',
  ]);
});
