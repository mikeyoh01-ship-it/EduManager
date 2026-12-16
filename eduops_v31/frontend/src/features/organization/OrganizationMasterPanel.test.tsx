import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { OrganizationMasterPanel } from './OrganizationMasterPanel';

declare const process: { env: { EDUOPS_RESTORED_ROWS?: string } };

vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));
vi.mock('../../api/client', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../api/client')>()),
  apiRequest: vi.fn(),
}));

const organization = { id: 'org-1', name: '가상 기관', active: true, version: 3 };
const requests = vi.mocked(apiRequest);

function setWritePermission(enabled: boolean) {
  vi.mocked(useAuth).mockReturnValue({
    user: null, loading: false, login: vi.fn(), logout: vi.fn(), refreshMe: vi.fn(), setUser: vi.fn(),
    hasPermission: (resource) => resource === 'ORGANIZATION' && enabled,
  });
}

function renderPanel() {
  render(
    <ConfigProvider theme={{ token: { motion: false } }}>
      <OrganizationMasterPanel />
    </ConfigProvider>,
  );
}

describe('OrganizationMasterPanel', () => {
  beforeEach(() => {
    const getComputedStyle = window.getComputedStyle.bind(window);
    vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => getComputedStyle(element));
    requests.mockReset();
    requests.mockImplementation(async (path) => {
      if (path.startsWith('/api/preferences/')) return { pageSize: 20, visibleColumns: [] };
      return { rows: [organization], totalCount: 1 };
    });
    setWritePermission(true);
  });

  afterEach(() => vi.restoreAllMocks());

  const restored = process.env.EDUOPS_RESTORED_ROWS;
  if (restored) it('keeps restored mixed names in API order across pages and search', async () => {
    const pages: { rows: { name: string }[]; totalCount: number }[] = JSON.parse(restored);
    expect(pages.map(p => p.rows.length)).toEqual([20, 7, 4]);
    requests.mockImplementation(async path => {
      if (path.startsWith('/api/preferences/')) return { pageSize: 20, visibleColumns: [] };
      const query = new URL(path, 'http://localhost').searchParams;
      expect(query.get('sort')).toBe('name,asc');
      if (query.get('keyword') === '가온' && query.get('page') === '1') return pages[2];
      return pages[Number(query.get('page')) - 1];
    });
    const checkPage = async (index: number) => {
      const names = pages[index].rows.map(row => row.name);
      await screen.findByText(names[0]);
      const cells = [...document.querySelectorAll('tbody td[data-column="name"]')].map(cell => cell.textContent);
      expect(cells).toEqual(names);
    };
    renderPanel();
    await checkPage(0);
    fireEvent.click(screen.getByRole('button', { name: '다음' }));
    await checkPage(1);
    fireEvent.change(screen.getByPlaceholderText('검색어 입력'), { target: { value: '가온' } });
    fireEvent.click(screen.getByRole('button', { name: '조회' }));
    await checkPage(2);
  });

  it('retries an organization search with the submitted keyword', async () => {
    const keyword = new URLSearchParams({ keyword: organization.name }).toString();
    const searchRequests: string[] = [];
    const defaultRequest = requests.getMockImplementation()!;
    requests.mockImplementation(async (path, init) => {
      if (path.includes(keyword)) {
        searchRequests.push(path);
        if (searchRequests.length === 1) throw new Error('List unavailable');
      }
      return defaultRequest(path, init);
    });
    renderPanel();
    await screen.findByText(organization.name);
    fireEvent.change(screen.getByPlaceholderText('검색어 입력'), { target: { value: organization.name } });
    fireEvent.click(screen.getByRole('button', { name: '조회' }));

    const error = await screen.findByText('기관 목록을 조회할 수 없습니다.');
    expect(screen.getByText('검색 결과를 확인할 수 없습니다.')).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

    expect(await screen.findByText(organization.name)).toBeVisible();
    expect(error).not.toBeInTheDocument();
    expect(searchRequests).toHaveLength(2);
    expect(searchRequests[1]).toBe(searchRequests[0]);
  }, 30_000);

  it('lists organizations and submits keyword search without showing write actions to a reader', async () => {
    setWritePermission(false);
    renderPanel();

    expect(await screen.findByText(organization.name)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '기관 등록' })).toBeNull();
    expect(screen.queryByRole('button', { name: '수정' })).toBeNull();
    fireEvent.change(screen.getByPlaceholderText('검색어 입력'), { target: { value: '가상 기관' } });
    fireEvent.click(screen.getByRole('button', { name: '조회' }));

    await waitFor(() => expect(requests).toHaveBeenCalledWith(
      expect.stringContaining(new URLSearchParams({ keyword: '가상 기관' }).toString()),
      expect.anything(),
    ));
  }, 15_000);

  it('reuses the registration key after a failed request', async () => {
    const keys: string[] = [];
    const defaultRequest = requests.getMockImplementation()!;
    requests.mockImplementation(async (path, init) => {
      if (init?.method !== 'POST') return defaultRequest(path, init);
      keys.push(new Headers(init.headers).get('Idempotency-Key') ?? '');
      expect(init.body).toBe(JSON.stringify({ name: '가상 신규 기관' }));
      if (keys.length === 1) throw new Error('connection lost');
      return organization;
    });
    renderPanel();
    await screen.findByText(organization.name);
    fireEvent.click(screen.getByRole('button', { name: '기관 등록' }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByLabelText('기관명'), { target: { value: '가상 신규 기관' } });
    fireEvent.click(within(dialog).getByRole('button', { name: '저장' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('기관 정보를 저장할 수 없습니다.');
    fireEvent.click(within(dialog).getByRole('button', { name: '저장' }));

    await waitFor(() => expect(keys).toHaveLength(2));
    expect(keys[0]).toMatch(/^[\da-f-]{36}$/i);
    expect(keys[1]).toBe(keys[0]);
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  }, 15_000);

  it('sends the displayed version on update and shows a server conflict', async () => {
    const defaultRequest = requests.getMockImplementation()!;
    requests.mockImplementation(async (path, init) => {
      if (init?.method !== 'PATCH') return defaultRequest(path, init);
      throw new ApiClientError(409, {
        code: 'ORGANIZATION_UPDATE_CONFLICT',
        message: '기관을 수정할 수 없습니다. 목록을 새로고침해 주세요.',
        fieldErrors: {},
        requestId: '',
      });
    });
    renderPanel();
    fireEvent.click(await screen.findByRole('button', { name: '수정' }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByLabelText('기관명'), { target: { value: '수정 기관' } });
    fireEvent.click(within(dialog).getByRole('button', { name: '저장' }));

    expect(await within(dialog).findByRole('alert')).toHaveTextContent('목록을 새로고침해 주세요.');
    expect(requests).toHaveBeenCalledWith('/api/organizations/org-1', {
      method: 'PATCH',
      body: JSON.stringify({ name: '수정 기관', active: true, version: 3 }),
    });
  }, 15_000);
});
