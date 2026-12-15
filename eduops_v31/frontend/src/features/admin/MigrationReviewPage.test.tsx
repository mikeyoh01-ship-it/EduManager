import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import MigrationReviewPage from './MigrationReviewPage';

vi.mock('../../api/client', async (original) => ({ ...await original<typeof import('../../api/client')>(), apiRequest: vi.fn() }));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));
afterEach(() => vi.resetAllMocks());

const mapping = { organization: 'O1', instructors: ['T1'], course: null };
const evidenceId = '00000000-0000-4000-8000-000000000001';
const row = { locator: '1:1:2', reasons: ['ORG_UNMATCHED'], revision: 0, decision: 'PENDING',
  mapping: { ...mapping, organization: null }, history: [] };
const report = { batch: 'a'.repeat(64), status: 'HOLD', queue: [row], blockers: [],
  before: { education: { count: 13, amount: '9007199254740993' }, payments: { count: 26, amount: '351' } } };

async function openReview(writable = true, item = row) {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({ hasPermission: () => writable });
  vi.mocked(apiRequest).mockResolvedValueOnce({ ...report, queue: [item] });
  render(<MigrationReviewPage />);
  fireEvent.click(await screen.findByText('검토'));
  return within(await screen.findByRole('dialog'));
}

it('submits the current batch and next revision without a client reviewer', async () => {
  const dialog = await openReview();
  expect(screen.getByText('13건 · 9,007,199,254,740,993원')).toBeVisible();
  fireEvent.change(dialog.getByLabelText('기관 ID'), { target: { value: 'O1' } });
  fireEvent.change(dialog.getByLabelText('증빙 ID (UUID)'), { target: { value: evidenceId } });
  vi.mocked(apiRequest).mockResolvedValueOnce({ ...report, status: 'READY_FOR_COMPARISON' });
  fireEvent.click(dialog.getByRole('button', { name: '승인' }));
  await screen.findByText('이관 결과 대기');
  expect(JSON.parse(String(vi.mocked(apiRequest).mock.calls[1][1]?.body))).toEqual({
    batch: report.batch, locator: row.locator, revision: 1, decision: 'APPROVE', mapping, evidenceId,
  });
});

it('prevents stale resubmission on rejection', async () => {
  const dialog = await openReview();
  fireEvent.change(dialog.getByLabelText('증빙 ID (UUID)'), { target: { value: evidenceId } });
  vi.mocked(apiRequest).mockRejectedValueOnce(new ApiClientError(409, {
    code: 'MIGRATION_STALE', message: '', requestId: '', fieldErrors: {},
  }));
  fireEvent.click(dialog.getByRole('button', { name: '반려' }));
  await screen.findByText(/검토 상태가 변경/);
  expect(JSON.parse(String(vi.mocked(apiRequest).mock.calls[1][1]?.body))).toMatchObject({ decision: 'REJECT', mapping: null });
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
});

it.each([[false, 'PENDING'], [true, 'BLOCKED']] as const)('prevents edits with permission %s in %s', async (canEdit, decision) => {
  const dialog = await openReview(canEdit, { ...row, decision });
  expect(dialog.queryByRole('button', { name: '승인' })).toBeNull();
  expect(dialog.queryByRole('button', { name: '반려' })).toBeNull();
});

it('shows the signed delta and affected row', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({ hasPermission: () => true });
  vi.mocked(apiRequest).mockResolvedValueOnce({ ...report, queue: [], status: 'DIFFERENCES',
    differences: [{ locator: '26:1:2', code: 'MISSING_ROW' }],
    delta: { education: { count: 0, amount: '0' }, payments: { count: -1, amount: '-26' } } });
  render(<MigrationReviewPage />);
  expect(await screen.findByText('-1건 · -26원')).toBeVisible();
  expect(screen.getByText('지급 26번 · 1시트 2행')).toBeVisible();
});
