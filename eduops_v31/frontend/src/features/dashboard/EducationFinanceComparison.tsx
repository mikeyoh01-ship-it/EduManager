import { Component, lazy, Suspense, useMemo, type ReactNode } from 'react';
import { Alert, Button, Card, Table } from 'antd';
import { formatEducationWon } from '../education/educationAmounts';
import { educationSeasons } from '../education/educationPeriod';

const EducationFinanceChart = lazy(() => import('./EducationFinanceChart'));

class FinanceChartBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  render() {
    if (this.state.failed) {
      return <Alert type="warning" showIcon message="차트를 표시할 수 없습니다. 아래 표에서 금액을 확인하세요." />;
    }
    return this.props.children;
  }
}

interface FinanceAmounts {
  revenue: string | null;
  contractedInstructorFee: string | null;
  missingRevenueCount: number;
  missingContractedInstructorFeeCount: number;
}

export interface EducationFinancePeriod extends FinanceAmounts {
  seasonCode: string | null;
}

export interface EducationFinanceYear extends FinanceAmounts {
  businessYear: number;
}

const emptyAmounts = { revenue: null, contractedInstructorFee: null, missingRevenueCount: 0,
  missingContractedInstructorFeeCount: 0 };

interface ComparisonRow extends FinanceAmounts {
  key: string;
  label: string;
}

function amount(value: string | null, missing: number) {
  return <>
    <div>{value === null ? '—' : `${formatEducationWon(value)}원`}</div>
    {missing > 0 && <small>미입력 {missing}건</small>}
  </>;
}

export function EducationFinanceComparison({ year, mode, periods, years, loading, error, onRetry }: {
  year: number | null;
  mode: 'season' | 'year';
  periods?: EducationFinancePeriod[];
  years?: EducationFinanceYear[];
  loading: boolean;
  error: string;
  onRetry: () => void;
}) {
  const firstYear = year === null ? 2000 : Math.max(2000, year - 4);
  const rows = useMemo<ComparisonRow[]>(() => {
    if (mode === 'season') return educationSeasons.map(({ value, label }) => ({
      key: value, label, ...(periods?.find(({ seasonCode }) => seasonCode === value) ?? emptyAmounts),
    }));
    if (year === null) return [];
    return Array.from({ length: year - firstYear + 1 }, (_, index) => {
      const businessYear = firstYear + index;
      return { key: String(businessYear), label: `${businessYear}년`,
        ...(years?.find((item) => item.businessYear === businessYear) ?? emptyAmounts) };
    });
  }, [firstYear, mode, periods, year, years]);
  const annual = periods?.find(({ seasonCode }) => seasonCode === null);
  const periodLabel = mode === 'season' ? '분기' : '연도';
  const title = year === null ? `교육 재무 ${periodLabel} 비교`
    : mode === 'season' ? `${year}년 교육 재무 분기 비교` : `교육 재무 연도 비교 (${firstYear}–${year}년)`;
  const tableRows = mode === 'year' ? rows : [...rows, { key: 'annual', label: '연간 합계', ...(annual ?? emptyAmounts) }];
  const hasPlottableValues = rows.some(({ revenue, contractedInstructorFee }) => revenue !== null || contractedInstructorFee !== null);

  return <Card title={title} loading={loading}>
    {error ? <Alert type="error" showIcon message={error}
      action={<Button size="small" onClick={onRetry}>다시 시도</Button>} /> : year === null
      ? '비교할 기준 사업연도를 선택해 주세요.'
      : (periods || years) && <>
        {hasPlottableValues && <FinanceChartBoundary>
          <Suspense fallback={null}><EducationFinanceChart rows={rows} /></Suspense>
        </FinanceChartBoundary>}
        <Table<ComparisonRow> size="small" rowKey="key" pagination={false}
          dataSource={tableRows}
          columns={[
            { title: periodLabel, dataIndex: 'label' },
            { title: '교육 매출', align: 'right', render: (_, row) => amount(row.revenue, row.missingRevenueCount) },
            { title: '세전 계약 강사료', align: 'right',
              render: (_, row) => amount(row.contractedInstructorFee, row.missingContractedInstructorFeeCount) },
          ]} />
      </>}
  </Card>;
}
