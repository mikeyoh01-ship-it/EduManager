import { fireEvent, render, waitFor } from '@testing-library/react';
import { gridCsvUrl } from '../components/CommonDataGrid/useGridCsv';
import { MemoryRouter } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import { useAuth } from '../app/AuthContext';
import { BookOrderPage } from './books/BookOrderPage';
import { CourseRunPage } from './education/CourseRunPage';
import { InstructorPaymentPage } from './payment/InstructorPaymentPage';
import { PlatformContractPage } from './platform/PlatformContractPage';
import { CourseMasterPage } from './course/CourseMasterPage';
import { InstructorPage } from './instructor/InstructorPage';
import { OrganizationMasterPanel } from './organization/OrganizationMasterPanel';
import { TaskChecklistPage } from './task/TaskChecklistPage';

vi.mock('../app/AuthContext', () => ({ useAuth: vi.fn() }));
vi.mock('../api/client', async importOriginal => ({
  ...await importOriginal<typeof import('../api/client')>(),
  apiRequest: async () => ({
    seasons: [], organizations: [], courses: [], rows: [], totalCount: 0,
    totals: { revenue: '123456', baseFee: '123456', netBookCost: '123456' },
    missingCounts: { revenue: 3, baseFee: 3 },
  }),
}));

it.each([
  { Page: CourseRunPage, resource: 'COURSE_RUN' },
  { Page: BookOrderPage, resource: 'BOOK_ORDER' },
  { Page: PlatformContractPage, resource: 'PLATFORM_CONTRACT' },
  { Page: InstructorPaymentPage, resource: 'INSTRUCTOR_PAYMENT' },
])('checks history and source permissions independently of financial totals for $resource', async ({ Page, resource }) => {
  const grants = new Set(['ORGANIZATION_HISTORY:DOWNLOAD']);
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (key, action) => grants.has(`${key}:${action}`),
  });
  const view = () => <MemoryRouter><Page organizationId="example" /></MemoryRouter>;
  const { container, rerender } = render(view());
  const grid = () => container.querySelector('table.edu-table');
  const hiddenForPrint = () => grid()?.closest('.edu-no-print');
  await waitFor(() => expect(grid()).toHaveAttribute('aria-busy', 'false'));
  expect(hiddenForPrint()).toBeInstanceOf(HTMLElement);
  expect(container.textContent).not.toContain('CSV 다운로드');
  grants.clear();
  grants.add(resource + ':DOWNLOAD');
  rerender(view());
  expect(hiddenForPrint()).toBeInstanceOf(HTMLElement);
  grants.add('ORGANIZATION_HISTORY:DOWNLOAD');
  rerender(view());
  expect(hiddenForPrint()).toBeNull();
  expect(container).not.toHaveTextContent(/123,456|미확인 3건/);
  const clicked = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
  try {
    fireEvent.change(container.querySelector('input[placeholder="검색어 입력"]')!, { target: { value: '미제출' } });
    const download = Array.from(container.querySelectorAll('button')).find(b => b.textContent?.includes('CSV 다운로드'));
    expect(download).toBeEnabled();
    fireEvent.click(download!);
    expect(clicked).toHaveBeenCalledOnce();
    const url = new URL((clicked.mock.instances[0] as unknown as HTMLAnchorElement).href);
    const routes: Record<string, string> = {
      COURSE_RUN: 'course-runs', BOOK_ORDER: 'book-orders', PLATFORM_CONTRACT: 'platform-contracts',
      INSTRUCTOR_PAYMENT: 'instructor-payments',
    };
    expect(url.pathname).toBe('/api/' + routes[resource] + '/export');
    expect(url.searchParams.get('organizationId')).toBe('example');
    expect(url.searchParams.get('keyword')).not.toBe('미제출');
    expect(url.searchParams.has('page')).toBe(false);
    expect(url.searchParams.getAll('columns')).toContain('organizationName');
    expect(url.searchParams.getAll('columns')).not.toEqual(expect.arrayContaining(['actions']));
    expect(url.searchParams.getAll('columns').some(key => ['revenue', 'unitPrice', 'baseFee'].includes(key))).toBe(false);
  } finally {
    clicked.mockRestore();
  }
  grants.add(resource + ':READ_FINANCE');
  rerender(view());
  await waitFor(() => expect(container).toHaveTextContent('123,456'));
  grants.delete('ORGANIZATION_HISTORY:DOWNLOAD');
  rerender(view());
  expect(hiddenForPrint()).toBeInstanceOf(HTMLElement);
  expect(container.textContent).not.toContain('CSV 다운로드');
});

it.each([
  { Page: CourseMasterPage, resource: 'COURSE_MASTER', path: 'admin/courses', key: 'code' },
  { Page: InstructorPage, resource: 'INSTRUCTOR', path: 'instructors', key: 'name' },
  { Page: OrganizationMasterPanel, resource: 'ORGANIZATION_HISTORY', path: 'organizations', key: 'name' },
  { Page: TaskChecklistPage, resource: 'TASK', path: 'tasks', key: 'taskType' },
])('downloads the submitted $resource search with only visible columns', async ({ Page, resource, path, key }) => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (name, action) => name === resource && action === 'DOWNLOAD',
  });
  const clicked = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
  try {
    const { container } = render(<Page />);
    const input = container.querySelector('input[placeholder="검색어 입력"]')!;
    fireEvent.change(input, { target: { value: '가상 & 교육' } });
    const button = (text: string) => Array.from(container.querySelectorAll('button')).find(b => b.textContent?.includes(text))!;
    fireEvent.click(button('조회'));
    await waitFor(() => expect(button('CSV 다운로드')).toBeEnabled());
    fireEvent.click(button('CSV 다운로드'));
    expect(clicked).toHaveBeenCalledOnce();
    const url = new URL((clicked.mock.instances[0] as unknown as HTMLAnchorElement).href);
    expect(url.pathname).toBe('/api/' + path + '/export');
    expect(url.searchParams.get('keyword')).toBe('가상 & 교육');
    expect(url.searchParams.getAll('columns')).toContain(key);
    expect(url.searchParams.getAll('columns')).not.toContain('actions');
    expect(url.searchParams.getAll('columns')).not.toContain('note');
  } finally {
    clicked.mockRestore();
  }
});

it('keeps submitted filters and sorting, replacing pagination with the selected columns in order', () => {
  const params = new URLSearchParams({ page: '3', size: '20', sort: 'purpose,desc', keyword: '교육 & 강사',
    season: 'WINTER', year: '2026', status: 'PAID', batchNo: '3', taxMode: 'PERSON_33', mismatchOnly: 'true' });
  const url = new URL(gridCsvUrl('/api/instructor-payments', params, ['purpose', 'netExpected']), 'https://example.test');
  expect(url.searchParams.getAll('columns')).toEqual(['purpose', 'netExpected']);
  url.searchParams.delete('columns');
  expect(params.get('page')).toBe('3');
  params.delete('page');
  params.delete('size');
  expect(url.searchParams.toString()).toBe(params.toString());
});
