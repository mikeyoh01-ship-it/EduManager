import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { PlatformContractModal } from './PlatformContractModal';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));

afterEach(() => vi.mocked(apiRequest).mockReset());

it('retries the contract and its owner options without losing contract edits', async () => {
  const api = vi.mocked(apiRequest);
  const contract = '/api/platform-contracts/contract-1';
  const owners = '/api/platform-contracts/options/owners?organizationId=org-1';
  api.mockRejectedValueOnce(new Error('Options unavailable'))
    .mockResolvedValueOnce(undefined)
    .mockResolvedValueOnce({ organizations: [{ id: 'org-1', name: '가상 기관' }], products: [], years: [2026] })
    .mockResolvedValueOnce({ organizationId: 'org-1', businessYear: 2026, serviceName: '가상 서비스', version: 4 })
    .mockRejectedValueOnce(new Error('Owners unavailable'))
    .mockResolvedValueOnce([]);

  render(<PlatformContractModal contractId="contract-1" initialYear={2026} canReadFinance={false}
    onClose={vi.fn()} onSaved={vi.fn()} />);
  await screen.findByText('계약 정보를 불러오지 못했습니다.');
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  const service = await screen.findByDisplayValue('가상 서비스');
  const ownerError = await screen.findByText('담당자를 불러오지 못했습니다.');
  fireEvent.change(service, { target: { value: '수정 중인 서비스' } });
  fireEvent.click(screen.getByRole('button', { name: '담당자 다시 조회' }));

  await waitFor(() => expect(ownerError).not.toBeInTheDocument());
  expect(service).toHaveValue('수정 중인 서비스');
  expect(api.mock.calls.map(([url]) => url)).toEqual([
    '/api/platform-contracts/options', contract, '/api/platform-contracts/options', contract, owners, owners,
  ]);
});

it('sends the version without finance fields and blocks resubmission on a conflict', async () => {
  vi.mocked(apiRequest).mockImplementation(async (path) => {
    if (path === '/api/platform-contracts/options') {
      return { organizations: [{ id: 'org-1', name: '가상 기관' }], products: [], years: [2026] };
    }
    if (path.startsWith('/api/platform-contracts/options/owners')) return [];
    const detail = { organizationId: 'org-1', organizationName: '가상 기관', businessYear: 2026,
      serviceName: '가상 서비스', version: 4 };
    return detail;
  });
  const api = vi.mocked(apiRequest);
  const loading = api.getMockImplementation();
  api.mockImplementation((path, options) => {
    if (options?.method === 'PATCH') {
      return Promise.reject(new ApiClientError(409, {
        code: 'PLATFORM_CONTRACT_STALE', message: '다른 사용자가 계약을 변경했습니다.', requestId: '', fieldErrors: {},
      }));
    }
    return loading!(path, options);
  });
  const onSaved = vi.fn();
  render(<PlatformContractModal contractId="contract-1" initialYear={2026} canReadFinance={false}
    onClose={vi.fn()} onSaved={onSaved} />);

  const service = await screen.findByDisplayValue('가상 서비스');
  await waitFor(() => expect(service).toBeEnabled());
  fireEvent.change(service, { target: { value: '수정된 가상 서비스' } });
  const save = screen.getByRole('button', { name: '저장' });
  fireEvent.click(save);

  expect(await screen.findByText('다른 사용자가 계약을 변경했습니다.')).toBeInTheDocument();
  expect(save).toBeDisabled();
  expect(onSaved).not.toHaveBeenCalled();
  const patch = api.mock.calls.find(([, options]) => options?.method === 'PATCH');
  expect(patch?.[0]).toBe('/api/platform-contracts/contract-1');
  expect(JSON.parse(String(patch?.[1]?.body))).toEqual({
    version: 4,
    contract: { organizationId: 'org-1', businessYear: 2026,
      serviceName: '수정된 가상 서비스', startDate: null, endDate: null },
  });
});
