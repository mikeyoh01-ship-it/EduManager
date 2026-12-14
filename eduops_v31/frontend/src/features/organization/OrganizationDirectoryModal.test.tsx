import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { OrganizationDirectoryModal } from './OrganizationDirectoryModal';

vi.mock('../../api/client', async (load) => ({
  ...await load<typeof import('../../api/client')>(), apiRequest: vi.fn(),
}));

const request = vi.mocked(apiRequest);
const props = { organization: { id: 'o1', name: '가상 기관' }, onClose: vi.fn() };
const department = { id: 'd1', name: '연수부', version: 0, active: true };
const contact = { id: 'c1', name: '가상담당자', email: 'test@example.invalid', departmentId: 'd1', active: true, version: 2 };
const data = { active: true, departments: [department], contacts: [contact] };
const endpoint = '/api/organizations/o1/directory';
afterEach(() => { request.mockReset(); });

it.each([[true, false], [false, true]])('keeps directory read-only for active=%s and manage=%s', async (active, manage) => {
  request.mockResolvedValueOnce({ ...data, active });
  render(<OrganizationDirectoryModal {...props} canManage={manage} />);
  await screen.findByText(contact.name);
  expect(screen.queryByText('담당자 등록')).toBeNull();
  expect(screen.queryByLabelText('가상담당자 수정')).toBeNull();
  const search = screen.getByLabelText('담당자 검색');
  fireEvent.change(search, { target: { value: 'not-found' } });
  expect(screen.queryByText(contact.name)).toBeNull();
  fireEvent.change(search, { target: { value: contact.email } });
  expect(screen.getByText(contact.name)).toBeInTheDocument();
  expect(request).toHaveBeenCalledTimes(1);
  expect(request.mock.calls[0][0]).toBe(endpoint);
  expect(request.mock.calls[0][1]?.cache).toBe('no-store');
});

it('registers a contact in an active department and uses the same ID after a lost response', async () => {
  request.mockResolvedValueOnce({ ...data, contacts: [], departments: [department, { ...department, id: 'd2', active: false, name: '중지부서' }] })
    .mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce(undefined).mockResolvedValueOnce(data);
  render(<OrganizationDirectoryModal {...props} canManage />);
  fireEvent.click(await screen.findByText('담당자 등록'));
  fireEvent.change(screen.getByLabelText('담당자명'), { target: { value: contact.name } });
  fireEvent.change(screen.getByLabelText('이메일'), { target: { value: contact.email } });
  fireEvent.mouseDown(screen.getByLabelText('소속 부서'));
  fireEvent.click(await screen.findByText('연수부'));
  expect(screen.queryByText('중지부서 (중지)')).toBeNull();
  fireEvent.click(screen.getByText('담당자 저장'));
  await screen.findByText(/저장 결과를 확인하지 못했습니다/);
  fireEvent.click(screen.getByText('담당자 저장'));
  await screen.findByText(contact.name);
  expect(request.mock.calls[1][0]).toMatch(/^\/api\/organizations\/o1\/directory\/contacts\/[a-f0-9-]{36}$/);
  expect(request.mock.calls[2][0]).toBe(request.mock.calls[1][0]);
  expect(JSON.parse(String(request.mock.calls[2][1]?.body))).toEqual({
    name: contact.name, departmentId: 'd1', phone: null, email: contact.email, active: true,
  });
});

it('reloads the directory after a concurrent department change', async () => {
  request.mockResolvedValueOnce(data).mockRejectedValueOnce(new ApiClientError(409, {
    code: 'DIRECTORY_STALE', message: '변경됨', fieldErrors: {}, requestId: '',
  })).mockResolvedValueOnce({ ...data, departments: [{ ...department, name: '신규 부서' }] });
  render(<OrganizationDirectoryModal {...props} canManage />);
  await screen.findByText(contact.name);
  fireEvent.click(screen.getByRole('tab', { name: '부서' }));
  fireEvent.click(screen.getByLabelText('연수부 수정'));
  fireEvent.change(screen.getByLabelText('부서명'), { target: { value: '변경 부서' } });
  fireEvent.click(screen.getByText('부서 저장'));
  await screen.findByText('변경됨');
  expect(request.mock.calls[1][0]).toBe(endpoint + '/departments/d1');
  expect(JSON.parse(String(request.mock.calls[1][1]?.body))).toEqual({ name: '변경 부서', version: 0, active: true });
  expect(screen.getByText('부서 저장').closest('button')).toBeDisabled();
  fireEvent.click(screen.getByText('닫고 다시 조회'));
  await waitFor(() => expect(screen.getByText('신규 부서')).toBeInTheDocument());
});
