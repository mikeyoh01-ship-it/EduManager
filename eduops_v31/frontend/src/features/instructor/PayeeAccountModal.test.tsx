import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest, ApiClientError } from '../../api/client';
import { InstructorPayeeModal } from './InstructorPayeeModal';

vi.mock('../../api/client', async (load) => ({
  ...await load<typeof import('../../api/client')>(), apiRequest: vi.fn(),
}));

const request = vi.mocked(apiRequest);
const path = '/api/payees/p1/secure-info';
const payee = { id: 'p1', name: 'Synthetic', type: 'PERSON', active: true };
afterEach(() => { request.mockReset(); vi.restoreAllMocks(); });

function openLinks(write: boolean, reveal: boolean) {
  request.mockResolvedValueOnce({ version: 1, linked: [payee, { ...payee, id: 'p2', active: false }], candidates: [] });
  render(<InstructorPayeeModal id="i1" name="Demo" canUpdate={false} canWriteAccount={write}
    canRevealAccount={reveal} onClose={vi.fn()} onChanged={vi.fn()} />);
}

async function selectReason() {
  fireEvent.mouseDown(await screen.findByLabelText('업무 사유', {}, { timeout: 5000 }));
  fireEvent.click(await screen.findByText('지급 준비'));
}

it('does not show account controls without explicit permissions', async () => {
  openLinks(false, false);
  await screen.findByText('활성');
  expect(screen.queryByText('계좌 등록')).toBeNull();
  expect(screen.queryByText('계좌 열람')).toBeNull();
  expect(request).toHaveBeenCalledTimes(1);
});

it('checks write scope before collecting account data', async () => {
  openLinks(true, false);
  request.mockRejectedValueOnce(new ApiClientError(403, { code: 'DENIED', message: 'denied', fieldErrors: {}, requestId: '' }));
  fireEvent.click(await screen.findByText('계좌 등록'));
  await screen.findByText('이 지급대상에 대한 계좌 처리 권한이 없습니다.');
  expect(screen.queryByLabelText('계좌번호')).toBeNull();
  expect(screen.queryByText('계좌 열람')).toBeNull();
});

it('retries uncertain registration with the same revision and clears the form after saving', async () => {
  openLinks(true, false);
  request.mockResolvedValueOnce(undefined).mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce({ revisionNo: 2 });
  fireEvent.click(await screen.findByText('계좌 등록'));
  await selectReason();
  for (const [label, value] of [['은행명', 'Demo'], ['계좌번호', '00000000'], ['예금주', 'Synthetic']]) {
    fireEvent.change(screen.getByLabelText(label), { target: { value } });
  }
  fireEvent.click(screen.getByText('계좌 저장'));
  fireEvent.click(await screen.findByText('같은 내용으로 재시도'));
  await screen.findByText('계좌 버전 2 등록 완료');
  expect(screen.queryByDisplayValue('00000000')).toBeNull();
  expect(request.mock.calls[2][0]).toMatch(/^\/api\/payees\/p1\/secure-info\/[a-f0-9-]{36}$/);
  expect(request.mock.calls[3][0]).toBe(request.mock.calls[2][0]);
  expect(request.mock.calls[3][1]?.body).toBe(request.mock.calls[2][1]?.body);
  expect(request.mock.calls[2][1]).toMatchObject({ method: 'PUT', cache: 'no-store' });
  expect(JSON.parse(String(request.mock.calls[2][1]?.body))).toEqual({
    bankName: 'Demo', accountNumber: '00000000', accountHolder: 'Synthetic', reasonCode: 'PAYMENT_PREPARATION',
  });
});

it.each(['pagehide', 'timeout'])('clears a reauthenticated account on %s', async event => {
  openLinks(false, true);
  request.mockResolvedValueOnce([{ id: 'r1', revisionNo: 1 }])
    .mockResolvedValueOnce({ bankName: 'Demo', accountNumber: '00000000', accountHolder: 'Synthetic' });
  fireEvent.click(await screen.findByText('계좌 열람'));
  await selectReason();
  expect(screen.queryByText('계좌 등록')).toBeNull();
  fireEvent.change(screen.getByLabelText('현재 비밀번호'), { target: { value: 'test-only' } });
  const timers = vi.spyOn(window, 'setTimeout');
  fireEvent.click(screen.getByText('재인증 후 열람'));
  await screen.findByText('00000000');
  expect(request.mock.calls[1][0]).toBe(path + '/revisions');
  expect(request.mock.calls[2][0]).toBe(path + '/r1/reveal');
  expect(request.mock.calls[2][1]).toMatchObject({ method: 'POST', cache: 'no-store' });
  expect(JSON.parse(String(request.mock.calls[2][1]?.body))).toEqual({
    currentPassword: 'test-only', reasonCode: 'PAYMENT_PREPARATION',
  });
  expect(screen.queryByDisplayValue('test-only')).toBeNull();
  const timeout = timers.mock.calls.find(([, delay]) => delay === 30000)?.[0];
  timers.mockRestore();
  if (event === 'pagehide') fireEvent(window, new Event('pagehide'));
  else {
    expect(timeout).toBeTypeOf('function');
    if (typeof timeout === 'function') act(() => { timeout(); });
  }
  await waitFor(() => expect(screen.queryByText('00000000')).toBeNull());
});
