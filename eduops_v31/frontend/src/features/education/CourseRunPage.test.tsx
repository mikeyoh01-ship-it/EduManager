import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import type { ModalProps } from 'antd';
import { MemoryRouter } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CourseRunPage } from './CourseRunPage';

vi.mock('../../api/client', () => ({ apiRequest: vi.fn() }));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));
vi.mock('antd', async (importOriginal) => {
  const antd = await importOriginal<typeof import('antd')>();
  return {
    ...antd,
    Modal: (props: ModalProps) => <antd.Modal {...props} transitionName="" maskTransitionName="" />,
  };
});

it('shows Seoul session times and assignments to a user with read access', async () => {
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
