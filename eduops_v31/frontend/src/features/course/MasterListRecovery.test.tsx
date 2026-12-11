import { fireEvent, render, screen } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { InstructorPage } from '../instructor/InstructorPage';
import { CourseMasterPage } from './CourseMasterPage';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));

const course = { id: 'course-1', code: 'C1', name: '가상 과정', active: true, revisionNo: 1, version: 1 };
const instructor = { id: 'instructor-1', name: '가상 강사', active: true, skills: [] };

afterEach(() => vi.resetAllMocks());

it.each([
  { Page: CourseMasterPage, endpoint: '/api/admin/courses', row: course, active: 'true',
    failure: '과정 목록을 불러오지 못했습니다.' },
  { Page: InstructorPage, endpoint: '/api/instructors', row: instructor, active: null,
    failure: '강사 목록을 불러오지 못했습니다.' },
])('retries $endpoint with the submitted keyword', async ({ Page, endpoint, row, active, failure }) => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({ hasPermission: () => false });
  const listRequests: URLSearchParams[] = [];
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (!url.startsWith(`${endpoint}?`)) return {};
    const params = new URLSearchParams(url.slice(endpoint.length + 1));
    listRequests.push(params);
    if (!params.get('keyword')) return { rows: [], totalCount: 0 };
    if (listRequests.length === 2) throw new Error('List unavailable');
    return { rows: [row], totalCount: 1 };
  });

  render(<Page />);
  await screen.findByText('검색 결과 0건');
  fireEvent.change(screen.getByPlaceholderText('검색어 입력'), { target: { value: '가상' } });
  fireEvent.click(screen.getByRole('button', { name: '조회' }));

  expect(await screen.findByText(failure)).toBeVisible();
  expect(screen.getByText('검색 결과를 확인할 수 없습니다.')).toBeVisible();
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  expect(await screen.findByText(row.name)).toBeVisible();
  expect(screen.getByText('검색 결과 1건')).toBeVisible();
  expect(screen.queryByText(failure)).toBeNull();
  expect(listRequests).toHaveLength(3);
  expect(listRequests[2].toString()).toBe(listRequests[1].toString());
  expect(listRequests[2].get('keyword')).toBe('가상');
  expect(listRequests[2].get('active')).toBe(active);
});

it('keeps the course list available after a failed deactivation', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_MASTER' && action === 'DEACTIVATE',
  });
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (url.endsWith('/deactivate')) throw new Error('Deactivation unavailable');
    if (url.startsWith('/api/admin/courses?')) return { rows: [course], totalCount: 1 };
    return {};
  });

  render(<CourseMasterPage />);
  fireEvent.click(await screen.findByRole('button', { name: '중지' }));

  expect(await screen.findByText('과정을 중지하지 못했습니다.')).toBeVisible();
  expect(screen.getByText(course.name)).toBeVisible();
  expect(screen.getByText('검색 결과 1건')).toBeVisible();
  expect(screen.queryByRole('button', { name: '다시 시도' })).toBeNull();
});
