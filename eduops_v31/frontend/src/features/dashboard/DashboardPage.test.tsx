import { fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { currentEducationPeriod } from '../education/educationPeriod';
import { DashboardPage } from './DashboardPage';

vi.mock('../../api/client', () => ({ apiRequest: vi.fn() }));
vi.mock('../../app/AuthContext', () => ({ useAuth: vi.fn() }));
vi.mock('./EducationFinanceChart', () => ({ default: () => <div /> }));

beforeEach(() => vi.resetAllMocks());

it('links the dashboard count to the same education period with the delay filter enabled', async () => {
  vi.mocked(useAuth, { partial: true }).mockReturnValue({
    hasPermission: (resource) => resource === 'DASHBOARD' || resource === 'COURSE_RUN',
  });
  const { year, season } = currentEducationPeriod();
  vi.mocked(apiRequest).mockResolvedValueOnce({
    settlementDelayedCount: 3, revenue: '999999999999999999', contractedInstructorFee: '0',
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
