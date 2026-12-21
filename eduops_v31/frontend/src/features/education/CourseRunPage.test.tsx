import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import type { ModalProps } from 'antd';
import { MemoryRouter } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CourseRunPage } from './CourseRunPage';
import { currentEducationPeriod } from './educationPeriod';
import { TaskChecklistPage } from '../task/TaskChecklistPage';

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));
vi.mock('antd', async (importOriginal) => {
  const antd = await importOriginal<typeof import('antd')>();
  return {
    ...antd,
    Modal: (props: ModalProps) => <antd.Modal {...props} transitionName="" maskTransitionName="" />,
  };
});

it.each([
  {
    collection: 'sessions', openButton: /^회\s*차$/, editButton: '수정', addButton: '회차 추가',
    confirmation: '이 회차를 삭제할까요?',
    record: { id: 'record-1', version: 3, title: '오전 회차', startAt: '2026-12-09T23:00:00Z', endAt: '2026-12-10T01:00:00Z' },
    recordLabel: '오전 회차', fieldLabel: '회차명',
  },
  {
    collection: 'assignments', openButton: /^강\s*사$/, editButton: '회차 수정', addButton: '강사 배정',
    confirmation: '이 강사 배정을 삭제할까요?',
    record: { id: 'record-1', version: 3, instructorId: 'instructor-1', instructorName: '테스트 강사', sessionIds: [] },
    recordLabel: '테스트 강사', fieldLabel: '강사',
  },
])('returns to the creation form when the edited record is deleted from $collection', async ({
  collection, openButton, editButton, addButton, confirmation, record, recordLabel, fieldLabel,
}) => {
  const listUrl = `/api/course-runs/run-1/${collection}`;
  const deleteUrl = `${listUrl}/${record.id}?version=${record.version}`;
  let completeDelete!: () => void;
  const pendingDelete = new Promise<void>((resolve) => { completeDelete = resolve; });
  let deleted = false;
  let assignmentReloadFailed = false;
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && (action === 'READ' || action === 'UPDATE'),
  });
  vi.mocked(apiRequest).mockImplementation(async (url, options) => {
    if (url.startsWith('/api/course-runs?')) {
      return { rows: [{ id: 'run-1', courseName: '교육 A', status: 'CONFIRMED' }], totalCount: 1 };
    }
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url === `${listUrl}/options`) return { instructors: [], sessions: [] };
    if (url === listUrl) {
      if (!deleted) return [record];
      if (collection === 'sessions') return [];
      if (!assignmentReloadFailed) {
        assignmentReloadFailed = true;
        throw new Error('Assignment list unavailable');
      }
      return [{ id: 'record-2', instructorName: '다른 강사', sessionIds: [] }];
    }
    if (url === deleteUrl && options?.method === 'DELETE') {
      await pendingDelete;
      deleted = true;
      return undefined;
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  const course = await screen.findByText('교육 A');
  fireEvent.click(within(course.closest('tr')!).getByRole('button', { name: openButton }));

  const row = await screen.findByText(recordLabel);
  const dialog = within(row.closest<HTMLElement>('[role="dialog"]')!);
  const edit = dialog.getByRole('button', { name: editButton });
  const remove = dialog.getByRole('button', { name: /^삭\s*제$/ });
  fireEvent.click(edit);
  expect(dialog.queryByRole('button', { name: addButton })).toBeNull();
  fireEvent.click(remove);
  const prompt = await screen.findByText(confirmation);
  const popup = within(prompt.closest<HTMLElement>('.ant-popconfirm-inner-content')!);
  fireEvent.click(popup.getByText('OK'));
  expect(edit).toBeDisabled();
  expect(remove).toBeDisabled();
  completeDelete();

  if (collection === 'assignments') {
    const retry = await dialog.findByRole('button', { name: '다시 시도' }, { timeout: 10000 });
    expect(dialog.queryByText(recordLabel)).toBeNull();
    await waitFor(() => expect(retry).toBeEnabled());
    fireEvent.click(retry);
    expect(await dialog.findByText('다른 강사')).toBeVisible();
  }
  expect(await dialog.findByRole('button', { name: addButton })).toBeVisible();
  await waitFor(() => expect(dialog.queryByText(recordLabel)).toBeNull());
  expect(dialog.getByLabelText(fieldLabel)).toHaveValue('');
  expect(apiRequest).toHaveBeenCalledWith(deleteUrl, { method: 'DELETE' });
});

it('shows Seoul session times and assignments to a user with read access', async () => {
  vi.mocked(apiRequest).mockClear();
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && action === 'READ',
  });
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (url.startsWith('/api/course-runs?')) {
      return { rows: [{ id: 'run-1', courseName: '교육 A', status: 'CONFIRMED' }], totalCount: 1 };
    }
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url === '/api/course-runs/run-1/sessions') {
      return [{
        id: 'session-1', startAt: '2026-12-09T23:00:00Z', endAt: '2026-12-10T01:00:00Z',
      }];
    }
    if (url === '/api/course-runs/run-1/assignments') {
      return [{ id: 'assignment-1', instructorName: '테스트 강사', sessionIds: ['session-1'] }];
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);

  const course = await screen.findByText('교육 A');
  const actions = within(course.closest<HTMLTableRowElement>('tr')!);
  fireEvent.click(actions.getByRole('button', { name: /^회\s*차$/ }));
  const session = await waitFor(() => {
    const time = screen.getByText('2026.12.10 08:00 ~ 2026.12.10 10:00');
    expect(time).toBeVisible();
    return time;
  });
  const sessions = within(session.closest<HTMLElement>('[role="dialog"]')!);
  expect(sessions.queryByText('회차 추가')).toBeNull();
  fireEvent.click(sessions.getByLabelText('Close', { selector: 'button' }));

  fireEvent.click(actions.getByRole('button', { name: /^강\s*사$/ }));
  const instructor = await waitFor(() => {
    const name = screen.getByText('테스트 강사');
    expect(name).toBeVisible();
    return name;
  });
  const assignments = within(instructor.closest<HTMLElement>('[role="dialog"]')!);
  expect(assignments.queryByText('회차 수정')).toBeNull();
  expect(assignments.queryByText('강사 배정')).toBeNull();
  expect(apiRequest).not.toHaveBeenCalledWith('/api/course-runs/run-1/assignments/options');
});

it('refreshes the session version after a delete conflict and requires another confirmation', async () => {
  const listUrl = '/api/course-runs/run-1/sessions';
  const deleteRequests: string[] = [];
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && (action === 'READ' || action === 'UPDATE'),
  });
  vi.mocked(apiRequest).mockImplementation(async (url, options) => {
    if (url.startsWith('/api/course-runs?')) {
      return { rows: [{ id: 'run-1', courseName: '교육 A', status: 'CONFIRMED' }], totalCount: 1 };
    }
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url === listUrl) {
      if (deleteRequests.length === 2) return [];
      return [{ id: 'record-1', version: deleteRequests.length + 1,
        title: deleteRequests.length ? '변경된 회차' : '오전 회차',
        startAt: '2026-12-09T23:00:00Z', endAt: '2026-12-10T01:00:00Z' }];
    }
    if (url.startsWith(`${listUrl}/record-1?`) && options?.method === 'DELETE') {
      deleteRequests.push(url);
      if (deleteRequests.length === 1) {
        throw new ApiClientError(409, { code: 'COURSE_SESSION_UPDATE_CONFLICT', message: '버전 충돌', fieldErrors: {}, requestId: 'test-conflict' });
      }
      return undefined;
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  const course = await screen.findByText('교육 A');
  fireEvent.click(within(course.closest('tr')!).getByRole('button', { name: /^회\s*차$/ }));
  const row = await screen.findByText('오전 회차');
  const dialog = within(row.closest<HTMLElement>('[role="dialog"]')!);
  async function confirmDelete() {
    const remove = dialog.getByRole('button', { name: /^삭\s*제$/ });
    await waitFor(() => expect(remove).toBeEnabled());
    fireEvent.click(remove);
    const prompt = await screen.findByText('이 회차를 삭제할까요?');
    fireEvent.click(within(prompt.closest<HTMLElement>('.ant-popconfirm-inner-content')!).getByText('OK'));
  }

  await confirmDelete();
  expect(await dialog.findByText('변경된 회차', {}, { timeout: 10000 })).toBeVisible();
  expect(dialog.getByText('회차가 변경되었거나 삭제되었습니다. 최신 회차를 확인해 주세요.')).toBeVisible();
  expect(deleteRequests).toEqual([`${listUrl}/record-1?version=1`]);

  await confirmDelete();
  await waitFor(() => expect(dialog.queryByText('변경된 회차')).toBeNull());
  expect(deleteRequests).toEqual([`${listUrl}/record-1?version=1`, `${listUrl}/record-1?version=2`]);
});

it('keeps assignments visible and restores editing after retrying unavailable options', async () => {
  let optionRequests = 0;
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && (action === 'READ' || action === 'UPDATE'),
  });
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (url.startsWith('/api/course-runs?')) {
      return { rows: [{ id: 'run-1', courseName: '교육 A', status: 'CONFIRMED' }], totalCount: 1 };
    }
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url === '/api/course-runs/run-1/assignments') {
      return [{ id: 'assignment-1', instructorName: '테스트 강사', sessionIds: [] }];
    }
    if (url === '/api/course-runs/run-1/assignments/options') {
      optionRequests += 1;
      if (optionRequests === 1) throw new Error('Options unavailable');
      return { instructors: [], sessions: [] };
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  const course = await screen.findByText('교육 A');
  fireEvent.click(within(course.closest('tr')!).getByRole('button', { name: /^강\s*사$/ }));

  const instructor = await screen.findByText('테스트 강사');
  const dialog = within(instructor.closest<HTMLElement>('[role="dialog"]')!);
  expect(instructor).toBeVisible();
  expect(dialog.getByText('강사와 회차 선택지를 불러오지 못했습니다.')).toBeVisible();
  expect(dialog.getByRole('button', { name: '회차 수정' })).toBeDisabled();
  expect(dialog.getByRole('button', { name: '강사 배정' })).toBeDisabled();

  fireEvent.click(dialog.getByRole('button', { name: '다시 시도' }));
  await waitFor(() => expect(dialog.getByRole('button', { name: '회차 수정' })).toBeEnabled());
  expect(dialog.getByRole('button', { name: '강사 배정' })).toBeEnabled();
  expect(dialog.queryByText('강사와 회차 선택지를 불러오지 못했습니다.')).toBeNull();
  expect(optionRequests).toBe(2);
});

it('closes the stale assignment editor and refreshes the row after a save conflict', async () => {
  const listUrl = '/api/course-runs/run-1/assignments';
  const updates: unknown[] = [];
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && (action === 'READ' || action === 'UPDATE'),
  });
  vi.mocked(apiRequest).mockImplementation(async (url, options) => {
    if (url.startsWith('/api/course-runs?')) {
      return { rows: [{ id: 'run-1', courseName: '교육 A', status: 'CONFIRMED' }], totalCount: 1 };
    }
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url === `${listUrl}/options`) return { instructors: [], sessions: [] };
    if (url === listUrl) return [{ id: 'record-1', instructorId: 'instructor-1', instructorName: '테스트 강사',
      primarySkill: updates.length ? '변경된 전문 분야' : '', sessionIds: [], version: updates.length + 1 }];
    if (url === `${listUrl}/record-1/sessions` && options?.method === 'PUT') {
      updates.push(JSON.parse(String(options.body)));
      if (updates.length === 1) throw new ApiClientError(409, {
        code: 'INSTRUCTOR_ASSIGNMENT_UPDATE_CONFLICT', message: '버전 충돌', fieldErrors: {}, requestId: 'test-conflict',
      });
      return undefined;
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  const course = await screen.findByText('교육 A');
  fireEvent.click(within(course.closest('tr')!).getByRole('button', { name: /^강\s*사$/ }));
  const row = await screen.findByText('테스트 강사');
  const dialog = within(row.closest<HTMLElement>('[role="dialog"]')!);
  fireEvent.click(dialog.getByRole('button', { name: '회차 수정' }));
  fireEvent.click(dialog.getByRole('button', { name: '회차 저장' }));

  expect(await dialog.findByText('변경된 전문 분야', {}, { timeout: 10000 })).toBeVisible();
  expect(dialog.getByText('강사 배정이 변경되었거나 삭제되었습니다. 최신 배정 내역을 확인해 주세요.')).toBeVisible();
  expect(dialog.queryByRole('button', { name: '회차 저장' })).toBeNull();
  expect(updates).toEqual([{ version: 1, sessionIds: [] }]);

  const edit = dialog.getByRole('button', { name: '회차 수정' });
  await waitFor(() => expect(edit).toBeEnabled());
  fireEvent.click(edit);
  fireEvent.click(dialog.getByRole('button', { name: '회차 저장' }));
  await waitFor(() => expect(updates).toEqual([{ version: 1, sessionIds: [] }, { version: 2, sessionIds: [] }]));
});

it('reloads the session list after a failed request without closing the dialog', async () => {
  let sessionRequests = 0;
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && action === 'READ',
  });
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (url.startsWith('/api/course-runs?')) {
      return { rows: [{ id: 'run-1', courseName: '교육 A', status: 'CONFIRMED' }], totalCount: 1 };
    }
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url === '/api/course-runs/run-1/sessions') {
      sessionRequests += 1;
      if (sessionRequests === 1) throw new Error('Sessions unavailable');
      return [{ id: 'session-1', title: '오전 회차', startAt: '2026-12-09T23:00:00Z', endAt: '2026-12-10T01:00:00Z' }];
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  const course = await screen.findByText('교육 A');
  fireEvent.click(within(course.closest('tr')!).getByRole('button', { name: /^회\s*차$/ }));

  const error = await screen.findByText('회차 목록을 불러오지 못했습니다.');
  const dialog = within(error.closest<HTMLElement>('[role="dialog"]')!);
  fireEvent.click(dialog.getByRole('button', { name: '다시 시도' }));

  expect(await dialog.findByText('오전 회차')).toBeVisible();
  expect(error).not.toBeInTheDocument();
  expect(sessionRequests).toBe(2);
});

it('copies teaching details into a new run with the latest revision and no financial or schedule history', async () => {
  const { year, season } = currentEducationPeriod();
  const source = { id: 'old', organizationId: 'org', courseId: 'course', revisionId: 'old-rev',
    courseName: '기존 과정', businessYear: year - 1, seasonCode: 'UNCLASSIFIED', status: 'CLOSED',
    timeSlot: '오전', lectureHours: 6, headcount: 25, scheduleStatus: 'CONFIRMED',
    startDate: '2024-01-01', endDate: '2024-01-02', revenue: 50000, contractedInstructorFee: 10000,
    plannedBookCost: 2000, settlementDelayed: true };
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && action !== 'UPDATE',
  });
  const submissions: unknown[] = [];
  vi.mocked(apiRequest).mockImplementation(async (url, init) => {
    if (url === '/api/course-runs/options') return {
      seasons: [{ businessYear: year, seasonCode: season, name: '현재 분기' }],
      organizations: [{ id: 'org', name: '교육기관' }],
      courses: [{ id: 'course', name: '새 과정', code: 'A', revisionId: 'latest', defaultHours: 3 }],
    };
    if (url.startsWith('/api/course-runs?')) return { rows: [source], totalCount: 1 };
    if (url === '/api/course-runs' && init?.method === 'POST') {
      submissions.push(JSON.parse(String(init.body)));
      return {};
    }
    throw new Error(`Unexpected request: ${url}`);
  });
  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  fireEvent.click(await screen.findByRole('button', { name: /^복\s*제$/ }));
  const dialog = await screen.findByRole('dialog', { name: '교육 개설 복제' });
  expect(await within(dialog).findByText('새 과정 (A)')).toBeVisible();
  expect(submissions).toHaveLength(0);
  fireEvent.click(within(dialog).getByRole('button', { name: /^등\s*록$/ }));
  await waitFor(() => expect(submissions).toEqual([{
    organizationId: 'org', courseId: 'course', revisionId: 'latest', businessYear: year, seasonCode: season,
    timeSlot: '오전', lectureHours: 6, headcount: 25, scheduleStatus: 'UNCONFIRMED',
  }]));
});

it('retries registration options without closing the education dialog', async () => {
  let optionRequests = 0;
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && (action === 'READ' || action === 'CREATE'),
  });
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (url === '/api/course-runs/options') {
      optionRequests += 1;
      if (optionRequests < 3) throw new Error('Options unavailable');
      return { seasons: [], courses: [], organizations: [] };
    }
    if (url.startsWith('/api/course-runs?')) return { rows: [], totalCount: 0 };
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  fireEvent.click(screen.getByRole('button', { name: '교육 개설 등록' }));
  const dialog = await screen.findByRole('dialog', { name: '교육 개설 등록' });
  expect(await within(dialog).findByText('교육 등록 정보를 불러오지 못했습니다.')).toBeVisible();
  const submit = within(dialog).getByRole('button', { name: /^등\s*록$/ });
  expect(submit).toBeDisabled();

  fireEvent.click(within(dialog).getByRole('button', { name: '다시 시도' }));

  await waitFor(() => expect(submit).toBeEnabled());
  expect(dialog).toBeVisible();
  expect(within(dialog).queryByText('교육 등록 정보를 불러오지 못했습니다.')).not.toBeInTheDocument();
  expect(optionRequests).toBe(3);
});

it('대시보드 원장 필터와 전체 연도 조건을 적용하고 원장 다운로드 권한을 확인한다', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' ||
      (resource === 'TASK' && action === 'READ') || (resource === 'INSTRUCTOR_PAYMENT' && action !== 'DOWNLOAD'),
  });
  const request = vi.mocked(apiRequest).mockResolvedValue({ seasons: [], organizations: [], courses: [],
    rows: [{ id: 'ledger', courseName: '미지급 교육', status: 'ENDED', followUpStatus: 'IN_PROGRESS' }], totalCount: 1 });
  render(<MemoryRouter initialEntries={['/course-runs?year=all&season=WINTER&issue=UNPAID&mine=true']}><CourseRunPage /></MemoryRouter>);
  await screen.findByText('미지급 교육');
  expect(screen.getByText('강사료 지급 업무 · 진행')).toBeInTheDocument();
  expect(screen.getByLabelText('내 담당 교육만')).toBeChecked();
  expect(request).toHaveBeenCalledWith('/api/course-runs?page=1&size=20&season=WINTER&issue=UNPAID&mine=true', expect.anything());
  expect(screen.queryByText('CSV 다운로드')).toBeNull();
  fireEvent.mouseDown(screen.getByRole('combobox', { name: '정산·원장 점검' }));
  fireEvent.click(await screen.findByTitle('전체 점검 항목'));
  expect(await screen.findByText('CSV 다운로드')).toBeInTheDocument();
  expect(request).toHaveBeenCalledWith('/api/course-runs?page=1&size=20&season=WINTER&mine=true', expect.anything());
  await act(async () => {
    fireEvent.click(screen.getByLabelText('내 담당 교육만'));
  });
  expect(screen.getByLabelText('내 담당 교육만')).not.toBeChecked();
  expect(request).toHaveBeenCalledWith('/api/course-runs?page=1&size=20&season=WINTER', expect.anything());
});

it('retries the filter options without reloading the current education list', async () => {
  const request = vi.mocked(apiRequest);
  let optionRequests = 0;
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && action === 'READ',
  });
  request.mockImplementation(async (url) => {
    if (url === '/api/course-runs/options') {
      if (++optionRequests === 1) throw new Error('Options unavailable');
      return { seasons: [{ businessYear: 2025, seasonCode: 'WINTER', name: '겨울 학기' }], courses: [], organizations: [] };
    }
    if (url.startsWith('/api/course-runs?')) return {
      rows: [{ id: 'run-1', courseName: '교육 A', status: 'CONFIRMED' }], totalCount: 1,
    };
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter initialEntries={['/course-runs?year=2025&season=WINTER']}><CourseRunPage /></MemoryRouter>);
  const row = await screen.findByText('교육 A');
  const retry = await screen.findByRole('button', { name: '연도·분기 다시 시도' });
  fireEvent.click(retry);

  expect(await screen.findByText('겨울 학기')).toBeVisible();
  expect(row).toBeVisible();
  expect(retry).not.toBeInTheDocument();
  expect(optionRequests).toBe(2);
  expect(request.mock.calls.map(([url]) => url).filter((url) => url.startsWith('/api/course-runs?')))
    .toEqual(['/api/course-runs?page=1&size=20&year=2025&season=WINTER']);
});

it('retries the education list with the same year and season filters', async () => {
  const listRequests: string[] = [];
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && action === 'READ',
  });
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url.startsWith('/api/course-runs?')) {
      listRequests.push(url);
      if (listRequests.length === 1) throw new Error('List unavailable');
      return { rows: [{ id: 'run-1', courseName: '교육 A', status: 'CONFIRMED' }], totalCount: 1 };
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter initialEntries={['/course-runs?year=2025&season=WINTER']}><CourseRunPage /></MemoryRouter>);
  const error = await screen.findByText('교육 목록을 불러오지 못했습니다.');
  expect(screen.getByRole('status')).toHaveTextContent('검색 결과를 확인할 수 없습니다.');
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

  expect(await screen.findByText('교육 A')).toBeVisible();
  expect(error).not.toBeInTheDocument();
  expect(listRequests).toEqual(Array(2).fill('/api/course-runs?page=1&size=20&year=2025&season=WINTER'));
});

it('resets to the first page when sorting and keeps the order on the next page', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && action === 'READ',
  });
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url.startsWith('/api/course-runs?')) {
      const query = new URLSearchParams(url.slice('/api/course-runs?'.length));
      const label = query.has('sort') ? '정렬' : '기본';
      return { rows: [{ id: 'run-1', courseName: `${label} ${query.get('page')}페이지`, status: 'CONFIRMED' }], totalCount: 21 };
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter initialEntries={['/course-runs?year=2025&season=WINTER']}><CourseRunPage /></MemoryRouter>);
  expect(await screen.findByText('기본 1페이지')).toBeVisible();
  const pageButton = (name: string) => screen.getByText(name, { selector: 'button, button span' }).closest('button')!;
  const sortButton = (name: string) => screen.getByText(name, { selector: 'th button span' }).closest('button')!;
  fireEvent.click(pageButton('다음'));
  expect(await screen.findByText('기본 2페이지')).toBeVisible();
  fireEvent.click(sortButton('과정명'));
  expect(await screen.findByText('정렬 1페이지')).toBeVisible();
  const courseHeader = sortButton('과정명').closest('th');
  const yearHeader = sortButton('연도').closest('th');
  expect(courseHeader).toHaveAccessibleName('과정명');
  expect(courseHeader).toHaveAttribute('aria-sort', 'ascending');
  expect(yearHeader).toHaveAccessibleName('연도');
  expect(yearHeader).not.toHaveAttribute('aria-sort');
  expect(pageButton('이전')).toBeDisabled();
  fireEvent.click(pageButton('다음'));
  expect(await screen.findByText('정렬 2페이지')).toBeVisible();
  expect(apiRequest).toHaveBeenLastCalledWith('/api/course-runs?page=2&size=20&sort=courseName%2Casc&year=2025&season=WINTER',
    expect.objectContaining({ signal: expect.any(AbortSignal) }));
});

it('returns to the last available page when the sorted list shrinks', async () => {
  let listShrank = false;
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && action === 'READ',
  });
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url.startsWith('/api/course-runs?')) {
      const query = new URLSearchParams(url.slice('/api/course-runs?'.length));
      if (query.get('page') === '3') {
        listShrank = true;
        return { rows: [], totalCount: 22 };
      }
      const label = listShrank ? '갱신' : query.has('sort') ? '정렬' : '기본';
      return {
        rows: [{ id: 'run-1', courseName: `${label} ${query.get('page')}페이지`, status: 'CONFIRMED' }],
        totalCount: listShrank ? 22 : 41,
      };
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter initialEntries={['/course-runs?year=2025&season=WINTER']}><CourseRunPage /></MemoryRouter>);
  expect(await screen.findByText('기본 1페이지')).toBeVisible();
  const nextButton = () => {
    const button = screen.getByText('다음').closest('button');
    if (!button) throw new Error('Missing next page button');
    expect(button).toHaveAccessibleName('다음');
    return button;
  };
  await act(async () => { fireEvent.click(screen.getByRole('button', { name: '과정명' })); });
  expect(screen.getByText('정렬 1페이지')).toBeVisible();
  await act(async () => { fireEvent.click(nextButton()); });
  expect(screen.getByText('정렬 2페이지')).toBeVisible();
  await act(async () => { fireEvent.click(nextButton()); });

  expect(await screen.findByText('갱신 2페이지', {}, { timeout: 10000 })).toBeVisible();
  expect(screen.getByText('2 / 2')).toBeVisible();
  expect(nextButton()).toBeDisabled();
  expect(apiRequest).toHaveBeenLastCalledWith('/api/course-runs?page=2&size=20&sort=courseName%2Casc&year=2025&season=WINTER',
    expect.objectContaining({ signal: expect.any(AbortSignal) }));
});

it.each(['PARTIAL', 'PAID'])('마감에서 교재비 차이를 알리고 지급 원장 %s 상태를 확인한다', async (ledger) => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => ['COURSE_RUN', 'BOOK_ORDER', 'INSTRUCTOR_PAYMENT'].includes(resource)
      && ['READ', 'READ_FINANCE', 'UPDATE', 'APPROVE'].includes(action),
  });
  vi.mocked(apiRequest).mockImplementation(async url => {
    if (url.startsWith('/api/course-runs?')) return {
      rows: [{ id: 'check-run', courseName: '검증 교육', version: 1, status: 'ENDED', settlementStatus: 'COMPLETE',
        plannedBookCost: 1000, confirmedBookCost: '900', instructorPaymentStatus: 'PARTIAL', paymentLedgerStatus: ledger }],
      totalCount: 1,
    };
    return { seasons: [], courses: [], organizations: [] };
  });
  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  const row = within((await screen.findByText('검증 교육')).closest('tr')!);
  fireEvent.click(row.getByText('마감 승인'));
  const dialog = within(await screen.findByRole('dialog'));
  expect(dialog.getByText(/예정 교재비 1,000원과 확정 교재비 900원/)).toBeInTheDocument();
  for (const label of ['운영 확인', '청구 확인', '입금 확인', '지급 확인']) fireEvent.click(dialog.getByText(label));
  const approve = dialog.getByRole('button', { name: '승인' });
  if (ledger === 'PARTIAL') {
    expect(dialog.getByText(/미지급 또는 부분 지급/)).toBeInTheDocument();
    expect(approve).toBeDisabled();
  } else {
    expect(dialog.getByText(/교육에 기록된 강사료 지급 상태가 다릅니다/)).toBeInTheDocument();
    expect(approve).toBeEnabled();
  }
});

it('정산 완료 후 네 항목을 확인해야 마감 승인을 보낸다', async () => {
  const updates: unknown[] = [];
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' &&
      ['READ', 'READ_FINANCE', 'UPDATE', 'SETTLE', 'APPROVE'].includes(action),
  });
  vi.mocked(apiRequest).mockImplementation(async (url, options) => {
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url.startsWith('/api/course-runs?')) return {
      rows: [{ id: 'run-end', courseName: '마감 시험', version: updates.length,
        status: updates.length === 2 ? 'CLOSED' : 'ENDED',
        settlementStatus: updates.length ? 'COMPLETE' : 'BILLED' }], totalCount: 1,
    };
    if (options?.method === 'PATCH') {
      updates.push([url, JSON.parse(String(options.body))]);
      return undefined;
    }
    throw new Error('Unexpected request: ' + url);
  });
  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  const row = within((await screen.findByText('마감 시험')).closest('tr')!);
  expect(row.getByText('마감 승인').closest('button')).toBeDisabled();
  fireEvent.click(row.getByText('정산 변경'));
  const modal = within(await screen.findByRole('dialog'));
  fireEvent.mouseDown(modal.getByRole('combobox', { name: '정산 상태' }));
  fireEvent.click(await screen.findByTitle('정산 완료'));
  fireEvent.click(modal.getByRole('button', { name: '변경' }));
  await waitFor(() => expect(row.getByText('마감 승인').closest('button')).toBeEnabled());
  fireEvent.click(row.getByText('마감 승인'));
  const approval = within(await screen.findByRole('dialog'));
  for (const label of ['운영 확인', '청구 확인', '입금 확인', '지급 확인']) {
    expect(approval.getByRole('button', { name: '승인' })).toBeDisabled();
    fireEvent.click(approval.getByText(label));
  }
  fireEvent.click(approval.getByRole('button', { name: '승인' }));
  await waitFor(() => expect(updates).toHaveLength(2));
  expect(updates).toEqual([
    ['/api/course-runs/run-end/settlement', { version: 0, settlementStatus: 'COMPLETE' }],
    ['/api/course-runs/run-end/status', { version: 1, status: 'CLOSED', operationsChecked: true,
      billingChecked: true, receiptChecked: true, paymentChecked: true }],
  ]);
  await waitFor(() => expect(row.queryByText('정산 변경')).toBeNull());
});

it('returns to the latest education list after a status transition conflict', async () => {
  const updates: unknown[] = [];
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && (action === 'READ' || action === 'UPDATE'),
  });
  vi.mocked(apiRequest).mockImplementation(async (url, options) => {
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url.startsWith('/api/course-runs?')) {
      return { rows: [{ id: 'run-1', courseName: '교육 A',
        status: updates.length ? 'PREPARING' : 'CONFIRMED', version: updates.length + 1 }], totalCount: 1 };
    }
    if (url === '/api/course-runs/run-1/status' && options?.method === 'PATCH') {
      updates.push(JSON.parse(String(options.body)));
      if (updates.length === 1) throw new ApiClientError(409, {
        code: 'COURSE_RUN_UPDATE_CONFLICT', message: '버전 충돌', fieldErrors: {}, requestId: 'test-conflict',
      });
      return undefined;
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  const course = await screen.findByText('교육 A');
  const row = within(course.closest('tr')!);
  async function changeStatus(label: string) {
    const open = row.getByRole('button', { name: '상태변경' });
    await waitFor(() => expect(open).toBeEnabled());
    fireEvent.click(open);
    const dialog = within(await screen.findByRole('dialog'));
    const select = dialog.getByRole('combobox', { name: '변경할 교육 상태' });
    fireEvent.mouseDown(select);
    fireEvent.click(await screen.findByTitle(label));
    fireEvent.click(dialog.getByRole('button', { name: '변경' }));
  }

  await changeStatus('준비');
  expect(await row.findByText('준비', {}, { timeout: 10000 })).toBeVisible();
  expect(screen.getByText('교육 상태를 저장하지 못했습니다. 최신 목록을 확인해 주세요.')).toBeVisible();
  expect(screen.queryByRole('dialog')).toBeNull();
  expect(updates).toEqual([{ version: 1, status: 'PREPARING' }]);

  await changeStatus('진행');
  await waitFor(() => expect(updates).toEqual([{ version: 1, status: 'PREPARING' }, { version: 2, status: 'RUNNING' }]));
});

it('retries edit options while preserving the selected education details', async () => {
  let optionRequests = 0;
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && (action === 'READ' || action === 'UPDATE'),
  });
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (url === '/api/course-runs/options') {
      if (++optionRequests < 3) throw new Error('Options unavailable');
      return { seasons: [{ businessYear: 2025, seasonCode: 'WINTER', name: '동계' }], courses: [],
        organizations: [{ id: 'org-1', name: '테스트 기관' }] };
    }
    if (url.startsWith('/api/course-runs?')) return {
      rows: [{ id: 'run-1', courseName: '교육 A', organizationId: 'org-1', businessYear: 2025,
        seasonCode: 'WINTER', scheduleStatus: 'CONFIRMED', status: 'CONFIRMED', version: 1, timeSlot: '오후' }],
      totalCount: 1,
    };
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter initialEntries={['/course-runs?year=2025']}><CourseRunPage /></MemoryRouter>);
  const row = within((await screen.findByText('교육 A')).closest('tr')!);
  fireEvent.click(row.getByRole('button', { name: '수정' }));
  const dialog = within(await screen.findByRole('dialog', { name: '교육 개설 수정' }));
  expect(await dialog.findByText('교육 수정에 필요한 선택 정보를 불러오지 못했습니다.')).toBeVisible();
  const save = dialog.getByRole('button', { name: '저장' });
  expect(save).toBeDisabled();
  fireEvent.click(dialog.getByRole('button', { name: '다시 시도' }));

  expect(await dialog.findByText('테스트 기관')).toBeVisible();
  expect(dialog.getByText('2025년')).toBeVisible();
  expect(dialog.getByLabelText('시간대')).toHaveValue('오후');
  expect(save).toBeEnabled();
  expect(optionRequests).toBe(3);
});

it('preserves the latest education details after a conflicting update', async () => {
  const updates: unknown[] = [];
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'COURSE_RUN' && (action === 'READ' || action === 'UPDATE'),
  });
  vi.mocked(apiRequest).mockImplementation(async (url, options) => {
    if (url === '/api/course-runs/options') return {
      seasons: [{ businessYear: 2026, seasonCode: 'WINTER', name: '동계' }],
      courses: [], organizations: [{ id: 'org-1', name: '테스트 기관' }],
    };
    if (url.startsWith('/api/course-runs?')) return {
      rows: [{ id: 'run-1', courseName: '교육 A', organizationId: 'org-1', businessYear: 2026,
        seasonCode: 'WINTER', scheduleStatus: 'CONFIRMED', status: 'CONFIRMED',
        version: updates.length + 1, timeSlot: updates.length ? '오후' : '오전' }], totalCount: 1,
    };
    if (url === '/api/course-runs/run-1' && options?.method === 'PUT') {
      updates.push(JSON.parse(String(options.body)));
      if (updates.length === 1) throw new ApiClientError(409, {
        code: 'COURSE_RUN_UPDATE_CONFLICT', message: '버전 충돌', fieldErrors: {}, requestId: 'test-conflict',
      });
      return undefined;
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  function editButton() {
    return within(screen.getByText('교육 A').closest('tr')!).getByRole('button', { name: '수정' });
  }
  await waitFor(() => expect(editButton()).toBeEnabled());
  fireEvent.click(editButton());
  let dialog = within(await screen.findByRole('dialog'));
  fireEvent.change(dialog.getByLabelText('시간대'), { target: { value: '저녁' } });
  fireEvent.click(dialog.getByRole('button', { name: '저장' }));

  expect(await screen.findByText('교육 개설 정보가 변경되었습니다. 최신 목록을 확인해 주세요.', {}, { timeout: 10000 })).toBeVisible();
  expect(screen.queryByRole('dialog')).toBeNull();
  await waitFor(() => expect(editButton()).toBeEnabled());
  fireEvent.click(editButton());
  dialog = within(await screen.findByRole('dialog'));
  expect(dialog.getByLabelText('시간대')).toHaveValue('오후');
  fireEvent.change(dialog.getByLabelText('시간대'), { target: { value: '저녁' } });
  fireEvent.click(dialog.getByRole('button', { name: '저장' }));
  await waitFor(() => expect(updates).toEqual([
    expect.objectContaining({ version: 1, timeSlot: '저녁' }),
    expect.objectContaining({ version: 2, timeSlot: '저녁' }),
  ]));
});

it('opens evidence for the selected course with separate upload and download permissions', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => (resource === 'COURSE_RUN' && action === 'READ') ||
      (resource === 'ATTACHMENT' && (action === 'READ' || action === 'DOWNLOAD')),
  });
  vi.mocked(apiRequest).mockImplementation(async url => {
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url.startsWith('/api/course-runs?')) {
      return { rows: [{ id: 'run-1', courseName: '교육 A', status: 'CONFIRMED' }], totalCount: 1 };
    }
    if (url === '/api/attachments?courseRunId=run-1') {
      return [{ id: 'a1', originalName: '보고서.pdf', sizeBytes: 333, createdAt: '2026-01-01T00:00:00Z' }];
    }
    throw new Error('Unexpected request');
  });
  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  fireEvent.click(await screen.findByText(/^증\s*빙$/, { selector: 'td button span' }));
  const file = await screen.findByText('보고서.pdf');
  const dialog = within(file.closest<HTMLElement>('[role="dialog"]')!);
  expect(dialog.getByText('다운로드')).toBeVisible();
  expect(dialog.queryByLabelText('증빙 파일')).toBeNull();
});

it('retries contract deadline loading within the open dialog', async () => {
  const deadlineUrl = '/api/course-runs/run-1/contract-deadlines';
  let attempts = 0;
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => (resource === 'COURSE_RUN' || resource === 'TASK') && action === 'READ',
  });
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url.startsWith('/api/course-runs?')) {
      return { rows: [{ id: 'run-1', courseName: '교육 A', status: 'CONFIRMED' }], totalCount: 1 };
    }
    if (url === deadlineUrl) {
      attempts += 1;
      if (attempts === 1) throw new Error('Contract deadlines unavailable');
      return { editable: false, deadlines: [{ type: 'PAYMENT_RECEIPT', dueDate: '2026-12-20', status: 'PENDING', version: 1 }] };
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  const deadlineButton = (await screen.findByText('계약 기한', { selector: 'td button, td button span' })).closest('button')!;
  expect(deadlineButton).toHaveAccessibleName('계약 기한');
  fireEvent.click(deadlineButton);
  const error = await screen.findByText('계약 기한을 불러오지 못했습니다.');
  const dialog = within(error.closest<HTMLElement>('[role="dialog"]')!);
  fireEvent.click(dialog.getByRole('button', { name: '다시 시도' }));

  expect(await dialog.findByText('2026-12-20')).toBeVisible();
  expect(error).not.toBeInTheDocument();
  expect(attempts).toBe(2);
});

it('retries the checklist with the same course, assignee and overdue filters', async () => {
  const overdueRequests: string[] = [];
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => (resource === 'COURSE_RUN' || resource === 'TASK') && action === 'READ',
  });
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (url === '/api/course-runs/options') return { seasons: [], courses: [], organizations: [] };
    if (url.startsWith('/api/course-runs?')) {
      return { rows: [{ id: 'run-1', courseName: '교육 A', status: 'CONFIRMED' }], totalCount: 1 };
    }
    if (url.startsWith('/api/tasks?')) {
      const params = new URLSearchParams(url.slice('/api/tasks?'.length));
      if (params.get('overdue') !== 'true') return { rows: [], totalCount: 0 };
      overdueRequests.push(url);
      if (overdueRequests.length === 1) throw new Error('Checklist unavailable');
      return { rows: [{ id: 'task-1', taskType: 'TRAINING_NOTICE', status: 'PLANNED', overdue: true }], totalCount: 1 };
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter><CourseRunPage /></MemoryRouter>);
  const checklistButton = (await screen.findByText('체크리스트', { selector: 'td button, td button span' })).closest('button')!;
  expect(checklistButton).toHaveAccessibleName('체크리스트');
  fireEvent.click(checklistButton);
  const overdue = await screen.findByLabelText('기한 초과만', { selector: 'input[type="checkbox"]' });
  fireEvent.click(screen.getByLabelText('내 담당만'));
  fireEvent.click(overdue);
  const error = await screen.findByText('업무 목록을 불러오지 못했습니다.');
  const dialog = within(error.closest<HTMLElement>('[role="dialog"]')!);
  expect(dialog.getByRole('status')).toHaveTextContent('검색 결과를 확인할 수 없습니다.');
  fireEvent.click(dialog.getByRole('button', { name: '다시 시도' }));

  expect(await dialog.findByText('교육 안내')).toBeVisible();
  expect(overdue).toBeChecked();
  expect(error).not.toBeInTheDocument();
  expect(overdueRequests).toHaveLength(2);
  expect(overdueRequests[1]).toBe(overdueRequests[0]);
  expect(overdueRequests[1]).toContain('runId=run-1');
  expect(overdueRequests[1]).toContain('mine=true');
});

it.each([
  { scenario: 'the task remains in the list', remains: true, failRefresh: false },
  { scenario: 'the task leaves the list', remains: false, failRefresh: false },
  { scenario: 'the first refresh fails', remains: true, failRefresh: true },
])('handles a checklist status conflict when $scenario', async ({ remains, failRefresh }) => {
  const updates: unknown[] = [];
  let refreshFailed = false;
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource, action) => resource === 'TASK' && (action === 'READ' || action === 'UPDATE'),
  });
  vi.mocked(apiRequest).mockImplementation(async (url, options) => {
    if (url.startsWith('/api/tasks?')) {
      if (updates.length && failRefresh && !refreshFailed) {
        refreshFailed = true;
        throw new Error('Checklist unavailable');
      }
      if (updates.length && !remains) return { rows: [], totalCount: 0 };
      return { rows: [{ id: 'task-1', subject: '교육 A', taskType: 'TRAINING_NOTICE',
        status: updates.length ? 'IN_PROGRESS' : 'PLANNED', version: updates.length ? 2 : 1 }], totalCount: 1 };
    }
    if (url === '/api/tasks/task-1' && options?.method === 'PATCH') {
      updates.push(JSON.parse(String(options.body)));
      if (updates.length === 1) {
        throw new ApiClientError(409, { code: 'CONFLICT', message: '버전 충돌', fieldErrors: {}, requestId: 'test-conflict' });
      }
      return undefined;
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<TaskChecklistPage />);
  fireEvent.click(await screen.findByRole('button', { name: '상태 변경' }));
  const dialog = within(await screen.findByRole('dialog'));
  const select = dialog.getByRole('combobox', { name: '변경할 업무 상태' });
  const save = dialog.getByRole('button', { name: '저장' });
  fireEvent.mouseDown(select);
  fireEvent.click(await screen.findByTitle('완료'));
  fireEvent.click(save);

  if (failRefresh) {
    expect(await dialog.findByText('최신 업무 목록을 불러오지 못했습니다.', {}, { timeout: 10000 })).toBeVisible();
    expect(save).toBeDisabled();
    fireEvent.click(dialog.getByRole('button', { name: '다시 시도' }));
  }
  if (!remains) {
    expect(await dialog.findByText('현재 목록에 이 업무가 없습니다. 창을 닫고 검색 조건을 확인하세요.', {}, { timeout: 10000 })).toBeVisible();
    expect(save).toBeDisabled();
    expect(dialog.queryByRole('button', { name: '최신 상태 불러오기' })).toBeNull();
    expect(updates).toEqual([{ status: 'COMPLETED', version: 1 }]);
    return;
  }
  const reload = await dialog.findByRole('button', { name: '최신 상태 불러오기' }, { timeout: 10000 });
  expect(save).toBeDisabled();
  fireEvent.click(reload);
  expect(save).toBeDisabled();
  fireEvent.mouseDown(select);
  fireEvent.click(await screen.findByTitle('완료'));
  fireEvent.click(save);

  await waitFor(() => expect(updates).toEqual([
    { status: 'COMPLETED', version: 1 }, { status: 'COMPLETED', version: 2 },
  ]));
});
