import { act, fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { currentEducationPeriod } from '../education/educationPeriod';
import { DashboardPage } from './DashboardPage';
import { EducationFinanceComparison } from './EducationFinanceComparison';

const chart = vi.hoisted(() => vi.fn(() => null));

vi.mock('../../api/client', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../api/client')>(),
  apiRequest: vi.fn(),
}));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));
vi.mock('./EducationFinanceChart', () => ({ default: chart }));

beforeEach(() => vi.resetAllMocks());

it('점검 항목의 연도와 분기를 교육현황에 전달한다', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({ hasPermission: () => true });
  vi.mocked(apiRequest).mockImplementation(async url => url.startsWith('/api/dashboard/education-finance?')
    ? { myUnsettledCount: 2, myUnpaidCount: 1, unsettledCount: 4, unpaidCount: 3, paymentMismatchCount: 2, bookMismatchCount: 0 }
    : []);
  const { year, season } = currentEducationPeriod();
  render(<MemoryRouter><DashboardPage /></MemoryRouter>);
  expect(await screen.findByRole('link', { name: '미정산 2건' })).toHaveAttribute('href',
    `/course-runs?year=${year}&season=${season}&issue=UNSETTLED&mine=true`);
  expect(screen.getByRole('link', { name: '미지급 1건' })).toHaveAttribute('href',
    `/course-runs?year=${year}&season=${season}&issue=UNPAID&mine=true`);
  for (const [label, issue] of [['종료 후 미정산', 'UNSETTLED'], ['종료 후 미지급', 'UNPAID'],
    ['지급 원장 불일치', 'PAYMENT_MISMATCH'], ['교재비 차이', 'BOOK_MISMATCH']]) {
    expect(await screen.findByRole('link', { name: label + ' 교육 보기' })).toHaveAttribute('href',
      `/course-runs?year=${year}&season=${season}&issue=${issue}`);
  }
});

it('keeps equal seasonal amounts and unclassified sales separate from the annual total', async () => {
  const figures = { revenue: '300000', contractedInstructorFee: '120000',
    missingRevenueCount: 0, missingContractedInstructorFeeCount: 0 };
  render(<EducationFinanceComparison year={2026} mode="season" loading={false} error="" onRetry={() => undefined}
    periods={[
      { ...figures, seasonCode: null, revenue: '650000', contractedInstructorFee: '240000',
        missingContractedInstructorFeeCount: 1 },
      { ...figures, seasonCode: 'UNCLASSIFIED', revenue: '50000', contractedInstructorFee: null,
        missingContractedInstructorFeeCount: 1 },
      { ...figures, seasonCode: 'WINTER' },
      { ...figures, seasonCode: 'SUMMER' },
    ]} />);
  const table = within(screen.getByRole('table'));
  expect(table.getAllByText('300,000원')).toHaveLength(2);
  expect(table.getAllByText('120,000원')).toHaveLength(2);
  expect(table.getByRole('row', { name: /미분류/ })).toHaveTextContent('50,000원—미입력 1건');
  const annual = within(table.getByRole('row', { name: /연간 합계/ }));
  expect(annual.getByText('650,000원')).toBeVisible();
  expect(annual.getByText('240,000원')).toBeVisible();
  expect(annual.getByText('미입력 1건')).toBeVisible();
  await vi.waitFor(() => expect(chart.mock.lastCall).toEqual(expect.arrayContaining([
    expect.objectContaining({ rows: [
      expect.objectContaining({ label: '동계', revenue: '300000' }),
      expect.objectContaining({ label: '상반기', revenue: null }),
      expect.objectContaining({ label: '하계', revenue: '300000' }),
      expect.objectContaining({ label: '하반기', revenue: null }),
      expect.objectContaining({ label: '미분류', revenue: '50000' }),
    ] }),
  ])), { timeout: 5000 });
});

it('keeps the exact finance amounts available when the chart cannot render', async () => {
  chart.mockImplementation(() => { throw new Error('Chart unavailable'); });

  render(<EducationFinanceComparison year={2026} mode="season" loading={false} error="" onRetry={() => undefined} periods={[
    { seasonCode: 'WINTER', revenue: '12500', contractedInstructorFee: '0',
      missingRevenueCount: 0, missingContractedInstructorFeeCount: 0 },
  ]} />, { onCaughtError: () => undefined });

  expect(await screen.findByText('차트를 표시할 수 없습니다. 아래 표에서 금액을 확인하세요.', {}, { timeout: 10000 })).toBeVisible();
  const table = within(screen.getByRole('table'));
  expect(table.getByText('12,500원')).toBeVisible();
  expect(table.getByText('0원')).toBeVisible();
});

it('retries only the failed comparison and keeps the other dashboard figures visible', async () => {
  let comparisonRequests = 0;
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource) => ['DASHBOARD', 'COURSE_RUN', 'PLATFORM_CONTRACT'].includes(resource),
  });
  vi.mocked(apiRequest).mockImplementation(async (url) => {
    if (url.startsWith('/api/dashboard/education-finance?')) return {
      settlementDelayedCount: 0, revenue: '30000', contractedInstructorFee: '0',
      missingRevenueCount: 0, missingContractedInstructorFeeCount: 0,
    };
    if (url.startsWith('/api/dashboard/platform-revenue?')) return {
      revenue: '40000', missingRevenueCount: 0, unclassifiedCount: 0,
    };
    if (url.startsWith('/api/dashboard/education-finance/seasons?')) {
      comparisonRequests += 1;
      if (comparisonRequests === 1) throw new Error('Comparison unavailable');
      return [{ seasonCode: 'WINTER', revenue: '12500', contractedInstructorFee: '0',
        missingRevenueCount: 0, missingContractedInstructorFeeCount: 0 }];
    }
    throw new Error(`Unexpected request: ${url}`);
  });

  render(<MemoryRouter><DashboardPage /></MemoryRouter>);
  const error = await screen.findByText('분기별 교육 재무 현황을 불러오지 못했습니다.');
  expect(screen.getByText('40,000')).toBeVisible();
  fireEvent.click(within(error.closest<HTMLElement>('[role="alert"]')!).getByRole('button', { name: '다시 시도' }));

  expect(await screen.findByText('12,500원', {}, { timeout: 10000 })).toBeVisible();
  expect(screen.getByText('40,000')).toBeVisible();
  expect(error).not.toBeInTheDocument();
  expect(comparisonRequests).toBe(2);
  const urls = vi.mocked(apiRequest).mock.calls.map(([url]) => url);
  expect(urls.filter((url) => url.startsWith('/api/dashboard/platform-revenue?'))).toHaveLength(1);
  expect(urls.filter((url) => url.startsWith('/api/dashboard/education-finance?'))).toHaveLength(1);
});

it('links the dashboard count to the same education period with the delay filter enabled', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource) => resource === 'DASHBOARD' || resource === 'COURSE_RUN',
  });
  const { year, season } = currentEducationPeriod();
  vi.mocked(apiRequest).mockResolvedValueOnce({
    settlementDelayedCount: 3, myUnsettledCount: 0, myUnpaidCount: 1, unsettledCount: 5, unpaidCount: 1, paymentMismatchCount: 1, bookMismatchCount: 2,
    revenue: '999999999999999999', contractedInstructorFee: '0',
    missingRevenueCount: 2, missingContractedInstructorFeeCount: 1,
  }).mockResolvedValueOnce([
    { seasonCode: 'WINTER', revenue: '12500', contractedInstructorFee: '0',
      missingRevenueCount: 3, missingContractedInstructorFeeCount: 0 },
    { seasonCode: null, revenue: '12500', contractedInstructorFee: '0',
      missingRevenueCount: 3, missingContractedInstructorFeeCount: 0 },
  ]).mockResolvedValueOnce([
    { businessYear: year - 1, revenue: '54321', contractedInstructorFee: null,
      missingRevenueCount: 0, missingContractedInstructorFeeCount: 1 },
  ]);

  render(<MemoryRouter><DashboardPage /></MemoryRouter>);

  expect(await screen.findByRole('link', { name: '정산 지연 교육 보기' })).toHaveAttribute(
    'href', `/course-runs?year=${year}&season=${season}&settlementDelayedOnly=true`,
  );
  expect(apiRequest).toHaveBeenCalledWith(`/api/dashboard/education-finance?year=${year}&season=${season}`,
    expect.objectContaining({ signal: expect.any(AbortSignal) }));
  expect(screen.queryByText('내 담당 교육 알림')).toBeNull();
  expect(screen.queryByText('종료 후 미지급')).toBeNull();
  expect(screen.queryByText('교재비 차이')).toBeNull();
  expect(screen.getByText('999,999,999,999,999,999')).toBeInTheDocument();
  expect(screen.getByText('미입력 2건')).toBeInTheDocument();
  expect(await screen.findByText('연간 합계')).toBeInTheDocument();
  expect(screen.getAllByText('12,500원')).toHaveLength(2);
  expect(screen.getAllByText('미입력 3건')).toHaveLength(2);
  fireEvent.click(screen.getByRole('radio', { name: '연도별' }));
  expect(await screen.findByText('54,321원')).toBeInTheDocument();
  expect(screen.getByText(`${year - 4}년`)).toBeInTheDocument();
  expect(apiRequest).toHaveBeenCalledWith(`/api/dashboard/education-finance/years?year=${year}`,
    expect.objectContaining({ signal: expect.any(AbortSignal) }));
});

it('does not request a count without course finance permission', () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource: string, action: string) => resource === 'DASHBOARD' || action === 'READ',
  });

  render(<MemoryRouter><DashboardPage /></MemoryRouter>);

  expect(screen.getByRole('alert')).toHaveTextContent('재무 조회 권한');
  expect(apiRequest).not.toHaveBeenCalled();
});

it('shows platform revenue independently of education finance access', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource) => resource === 'DASHBOARD' || resource === 'PLATFORM_CONTRACT',
  });
  vi.mocked(apiRequest).mockResolvedValue({ revenue: '0', missingRevenueCount: 1, unclassifiedCount: 0 });

  render(<MemoryRouter><DashboardPage /></MemoryRouter>);

  expect(await screen.findByText('미입력 1건')).toBeInTheDocument();
  expect(screen.getByText('플랫폼 계약 매출')).toBeInTheDocument();
  expect(screen.queryByText('교육 매출')).not.toBeInTheDocument();
  expect(apiRequest).toHaveBeenCalledTimes(1);
});

it('keeps the new year’s platform revenue when the previous request resolves late', async () => {
  const { year, season } = currentEducationPeriod();
  const otherYear = year === 2000 ? 2001 : year - 1;
  const oldRevenue = { revenue: '11000', missingRevenueCount: 0, unclassifiedCount: 0 };
  let finishOldRequest!: (result: typeof oldRevenue) => void;
  const oldRequest = new Promise<typeof oldRevenue>((resolve) => { finishOldRequest = resolve; });
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource) => resource === 'DASHBOARD' || resource === 'PLATFORM_CONTRACT',
  });
  vi.mocked(apiRequest)
    .mockReturnValueOnce(oldRequest)
    .mockResolvedValueOnce({ revenue: '22000', missingRevenueCount: 0, unclassifiedCount: 0 });

  render(<MemoryRouter><DashboardPage /></MemoryRouter>);
  const oldSignal = vi.mocked(apiRequest).mock.calls[0]?.[1]?.signal;
  expect(oldSignal?.aborted).toBe(false);
  fireEvent.change(screen.getByRole('spinbutton', { name: '사업연도' }), { target: { value: String(otherYear) } });

  expect(await screen.findByText('22,000')).toBeVisible();
  expect(oldSignal?.aborted).toBe(true);
  expect(apiRequest).toHaveBeenLastCalledWith(`/api/dashboard/platform-revenue?year=${otherYear}&season=${season}`,
    expect.objectContaining({ signal: expect.any(AbortSignal) }));

  await act(async () => { finishOldRequest(oldRevenue); });
  expect(screen.getByText('22,000')).toBeVisible();
  expect(screen.queryByText('11,000')).toBeNull();
});

it('shows exact book costs with their order data completeness', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource) => resource === 'DASHBOARD' || resource === 'BOOK_ORDER',
  });
  vi.mocked(apiRequest).mockResolvedValue({
    netBookCost: '1000000000000000001', unclassifiedOrderCount: 0, missingItemsOrderCount: 1,
  });

  render(<MemoryRouter><DashboardPage /></MemoryRouter>);

  expect(await screen.findByText('품목 정보 없음 1건')).toBeInTheDocument();
  expect(screen.getByText('교재 순비용')).toBeInTheDocument();
  expect(screen.getByText('1,000,000,000,000,000,001')).toBeInTheDocument();
});
