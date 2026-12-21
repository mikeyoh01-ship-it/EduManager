import { useEffect, useState } from 'react';
import { Alert, Button, Card, InputNumber, Segmented, Select, Space, Statistic } from 'antd';
import { Link } from 'react-router-dom';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { currentEducationPeriod, educationSeasons } from '../education/educationPeriod';
import { formatEducationWon } from '../education/educationAmounts';
import { educationIssues } from '../education/educationIssues';
import { EducationFinanceComparison, type EducationFinancePeriod, type EducationFinanceYear } from './EducationFinanceComparison';

interface EducationFinance {
  revenue: string | null;
  contractedInstructorFee: string | null;
  missingRevenueCount: number;
  missingContractedInstructorFeeCount: number;
  settlementDelayedCount: number;
  unsettledCount: number;
  myUnsettledCount: number;
  myUnpaidCount: number | null;
  unpaidCount: number | null;
  paymentMismatchCount: number | null;
  bookMismatchCount: number | null;
}

interface PlatformRevenue {
  revenue: string | null;
  missingRevenueCount: number;
  unclassifiedCount: number;
}

interface BookCost {
  netBookCost: string | null;
  unclassifiedOrderCount: number;
  missingItemsOrderCount: number;
}

function usePeriodMetric<T>(endpoint: string, query: string, enabled: boolean, failureMessage: string) {
  const [result, setResult] = useState<{ query: string; value: T }>();
  const [failure, setFailure] = useState<{ query: string; message: string }>();
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    if (!enabled) return;
    const controller = new AbortController();
    setFailure(undefined);
    setResult(undefined);
    apiRequest<T>(`${endpoint}?${query}`, { signal: controller.signal })
      .then((value) => { if (!controller.signal.aborted) setResult({ query, value }); })
      .catch((cause: unknown) => {
        if (!controller.signal.aborted) {
          setFailure({ query, message: cause instanceof ApiClientError ? cause.message : failureMessage });
        }
      });
    return () => controller.abort();
  }, [endpoint, query, enabled, failureMessage, revision]);

  const value = enabled && result?.query === query ? result.value : undefined;
  const error = enabled && failure?.query === query ? failure.message : '';
  return { value, error, loading: enabled && value === undefined && !error, retry: () => setRevision((value) => value + 1) };
}

export function DashboardPage() {
  const { hasPermission } = useAuth();
  const canReadFinance = hasPermission('DASHBOARD', 'READ_FINANCE');
  const canReadEducation = canReadFinance && hasPermission('COURSE_RUN', 'READ') && hasPermission('COURSE_RUN', 'READ_FINANCE');
  const canReadPlatform = canReadFinance && hasPermission('PLATFORM_CONTRACT', 'READ')
    && hasPermission('PLATFORM_CONTRACT', 'READ_FINANCE');
  const canReadBooks = canReadFinance && hasPermission('BOOK_ORDER', 'READ') && hasPermission('BOOK_ORDER', 'READ_FINANCE');
  const [period, setPeriod] = useState<{ year: number | null; season: string }>(currentEducationPeriod);
  const [comparisonMode, setComparisonMode] = useState<'season' | 'year'>('season');
  const yearValid = period.year === null || (Number.isInteger(period.year) && period.year >= 2000 && period.year <= 2200);
  const params = new URLSearchParams();
  if (period.year !== null) params.set('year', String(period.year));
  if (period.season !== 'all') params.set('season', period.season);
  const query = params.toString();

  const educationMetric = usePeriodMetric<EducationFinance>(
    '/api/dashboard/education-finance', query, canReadEducation && yearValid, '교육 재무 현황을 불러오지 못했습니다.');
  const platformMetric = usePeriodMetric<PlatformRevenue>(
    '/api/dashboard/platform-revenue', query, canReadPlatform && yearValid, '플랫폼 계약 매출을 불러오지 못했습니다.');
  const bookMetric = usePeriodMetric<BookCost>(
    '/api/dashboard/book-cost', query, canReadBooks && yearValid, '교재 순비용을 불러오지 못했습니다.');
  const comparison = usePeriodMetric<EducationFinancePeriod[]>(
    '/api/dashboard/education-finance/seasons', `year=${period.year ?? ''}`,
    canReadEducation && yearValid && period.year !== null && comparisonMode === 'season',
    '분기별 교육 재무 현황을 불러오지 못했습니다.');
  const annualComparison = usePeriodMetric<EducationFinanceYear[]>(
    '/api/dashboard/education-finance/years', `year=${period.year ?? ''}`,
    canReadEducation && yearValid && period.year !== null && comparisonMode === 'year',
    '연도별 교육 재무 현황을 불러오지 못했습니다.');

  if (!canReadEducation && !canReadPlatform && !canReadBooks) {
    return <Alert type="info" showIcon message="대시보드의 재무 현황을 보려면 재무 조회 권한이 필요합니다." />;
  }

  const { value: finance, loading } = educationMetric;
  const count = finance?.settlementDelayedCount;
  const myAlerts = [
    { label: '미정산', value: 'UNSETTLED', total: finance?.myUnsettledCount },
    { label: '미지급', value: 'UNPAID', total: hasPermission('INSTRUCTOR_PAYMENT', 'READ')
      && hasPermission('INSTRUCTOR_PAYMENT', 'READ_FINANCE') ? finance?.myUnpaidCount : null },
  ].filter(item => (item.total ?? 0) > 0);
  const platform = platformMetric.value;
  const books = bookMetric.value;
  const listParams = new URLSearchParams({ year: period.year === null ? 'all' : String(period.year),
    season: period.season, settlementDelayedOnly: 'true' });
  const card = <Card size="small" hoverable={yearValid && count !== undefined}
    loading={loading}>
    <Statistic title="정산 지연" value={count ?? '—'} suffix={count === undefined ? undefined : '건'} />
    {yearValid && count !== undefined && <span>정산 지연 교육 보기</span>}
  </Card>;

  return <Space direction="vertical" size="middle" style={{ width: '100%' }}>
    <Space wrap>
      <InputNumber aria-label="사업연도" placeholder="전체 연도" min={2000} max={2200} precision={0}
        value={period.year} onChange={(year) => setPeriod((value) => ({ ...value, year }))} style={{ width: 130 }} />
      <Select aria-label="분기" value={period.season} style={{ width: 135 }}
        options={[{ value: 'all', label: '전체 분기' }, ...educationSeasons]}
        onChange={(season) => setPeriod((value) => ({ ...value, season }))} />
    </Space>
    {!yearValid && <Alert type="warning" message="사업연도는 2000년부터 2200년까지 선택할 수 있습니다." />}
    {Object.entries({ education: educationMetric, platform: platformMetric, books: bookMetric }).map(([key, metric]) =>
      metric.error && <Alert key={key} type="error" showIcon message={metric.error}
        action={<Button size="small" onClick={metric.retry}>다시 시도</Button>} />)}
    {yearValid && canReadEducation && myAlerts.length > 0 && <Alert type="warning" showIcon
      message={<Space wrap>
        <strong>내 담당 교육 알림</strong>
        {myAlerts.map(({ label, value, total }) => {
          const target = new URLSearchParams({ year: String(period.year ?? 'all'), season: period.season,
            issue: value, mine: 'true' });
          return <Link key={value} to={`/course-runs?${target}`}>{label} {total}건</Link>;
        })}
      </Space>}
      description="선택한 기간에 종료된 교육입니다. 업무를 완료해도 정산·지급 내역이 반영될 때까지 표시됩니다." />}
    <Space wrap align="start">
      {canReadEducation && <>
      <Card size="small" loading={loading}>
        <Statistic title="교육 매출" value={formatEducationWon(finance?.revenue)}
          formatter={() => formatEducationWon(finance?.revenue)} suffix={finance?.revenue != null ? '원' : undefined} />
        {finance && <span>미입력 {finance.missingRevenueCount}건</span>}
      </Card>
      <Card size="small" loading={loading}>
        <Statistic title="세전 계약 강사료" value={formatEducationWon(finance?.contractedInstructorFee)}
          formatter={() => formatEducationWon(finance?.contractedInstructorFee)}
          suffix={finance?.contractedInstructorFee != null ? '원' : undefined} />
        {finance && <span>미입력 {finance.missingContractedInstructorFeeCount}건</span>}
      </Card>
      {yearValid && count !== undefined
        ? <Link to={`/course-runs?${listParams}`} aria-label="정산 지연 교육 보기" style={{ display: 'block' }}>{card}</Link>
        : card}
      {yearValid && finance && educationIssues.map(({ value, label, count: field, source }) => {
        const total = finance[field];
        if (total == null || !hasPermission(source, 'READ') || !hasPermission(source, 'READ_FINANCE')) return null;
        const target = new URLSearchParams({ year: String(period.year ?? 'all'), season: period.season, issue: value });
        return <Link key={value} to={`/course-runs?${target}`} aria-label={`${label} 교육 보기`}>
          <Card size="small" hoverable>
            <Statistic title={label} value={total} suffix="건" />
            <span>교육 목록 보기</span>
          </Card>
        </Link>;
      })}
      </>}
      {canReadPlatform && <Card size="small" loading={platformMetric.loading}>
        <Statistic title="플랫폼 계약 매출" value={platform?.revenue ?? '—'}
          formatter={() => formatEducationWon(platform?.revenue)} suffix={platform?.revenue != null ? '원' : undefined} />
        {platform && <div>미입력 {platform.missingRevenueCount}건</div>}
        {platform && (period.season === 'all' || period.season === 'UNCLASSIFIED') && <div>분기 미분류 {platform.unclassifiedCount}건</div>}
      </Card>}
      {canReadBooks && <Card size="small" loading={bookMetric.loading}>
        <Statistic title="교재 순비용" value={books?.netBookCost ?? '—'}
          formatter={() => formatEducationWon(books?.netBookCost)} suffix={books?.netBookCost != null ? '원' : undefined} />
        {books && books.missingItemsOrderCount > 0 && <div>품목 정보 없음 {books.missingItemsOrderCount}건</div>}
        {books && (period.season === 'all' || period.season === 'UNCLASSIFIED') &&
          <div>분기 미분류 {books.unclassifiedOrderCount}건</div>}
      </Card>}
    </Space>
    {canReadEducation && yearValid && <>
      <Segmented aria-label="교육 재무 비교 단위" value={comparisonMode} onChange={setComparisonMode}
        options={[{ value: 'season', label: '분기별' }, { value: 'year', label: '연도별' }]} />
      <EducationFinanceComparison year={period.year} mode={comparisonMode}
        periods={comparisonMode === 'season' ? comparison.value : undefined}
        years={comparisonMode === 'year' ? annualComparison.value : undefined}
        loading={comparisonMode === 'season' ? comparison.loading : annualComparison.loading}
        error={comparisonMode === 'season' ? comparison.error : annualComparison.error}
        onRetry={comparisonMode === 'season' ? comparison.retry : annualComparison.retry} />
    </>}
  </Space>;
}
