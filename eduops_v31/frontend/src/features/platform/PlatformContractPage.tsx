import { useEffect, useState } from 'react';
import { Alert, Button, InputNumber, Space, Tag } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CommonDataGrid, type GridColumnMeta } from '../../components/CommonDataGrid/CommonDataGrid';
import { useGridCsv } from '../../components/CommonDataGrid/useGridCsv';
import { formatEducationWon } from '../education/educationAmounts';
import type { ApiPageResponse } from '../../types/api';
import { PlatformBillingModal } from './PlatformBillingModal';
import { PlatformContractModal } from './PlatformContractModal';
import { PlatformProductModal } from './PlatformProductModal';

interface PlatformContract {
  id: string;
  organizationName: string;
  businessYear: number;
  serviceName: string | null;
  startDate: string | null;
  endDate: string | null;
  status: string | null;
  settlementStatus: string | null;
  revenue: number | null;
  revenueExact?: string | null;
  renewalDueDate?: string | null;
  renewalLeadDays?: number | null;
}

const currentYear = Number(new Intl.DateTimeFormat('en', { timeZone: 'Asia/Seoul', year: 'numeric' }).format(new Date()));

function displayStatus(value: string | null) {
  return !value || value === 'UNKNOWN' ? '미확인' : value;
}

export function PlatformContractPage({ organizationId }: { organizationId?: string }) {
  const { hasPermission } = useAuth();
  const canReadFinance = hasPermission('PLATFORM_CONTRACT', 'READ_FINANCE');
  const [productManager, setProductManager] = useState(false);
  const [billingContract, setBillingContract] = useState<string>();
  const canUpdate = !organizationId && hasPermission('PLATFORM_CONTRACT', 'UPDATE');
  const [editor, setEditor] = useState<{ contractId?: string }>();
  const [refresh, setRefresh] = useState(0);
  const [result, setResult] = useState<ApiPageResponse<PlatformContract>>();
  const { rememberQuery, onExportCsv } = useGridCsv('/api/platform-contracts');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [keyword, setKeyword] = useState('');
  const [search, setSearch] = useState('');
  const [year, setYear] = useState<number | null>(currentYear);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);

  useEffect(() => {
    const request = new AbortController();
    const params = new URLSearchParams({ page: String(page), size: String(pageSize), keyword: search });
    if (year !== null) params.set('year', String(year));
    if (organizationId) params.set('organizationId', organizationId);
    setLoading(true);
    setError('');
    setResult(undefined);
    apiRequest<ApiPageResponse<PlatformContract>>(`/api/platform-contracts?${params}`, { signal: request.signal })
      .then((data) => { if (!request.signal.aborted) { rememberQuery(params); setResult(data); } })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) {
          setError(cause instanceof ApiClientError ? cause.message : '플랫폼 계약 목록을 불러오지 못했습니다.');
        }
      })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [page, pageSize, search, year, refresh, organizationId]);

  const columns: GridColumnMeta<PlatformContract>[] = [
    { key: 'businessYear', title: '연도', align: 'center', width: 90 },
    { key: 'organizationName', title: '기관', align: 'left', width: 180 },
    { key: 'serviceName', title: '서비스', align: 'left', width: 220 },
    { key: 'startDate', title: '계약 시작일', align: 'center', width: 130 },
    { key: 'endDate', title: '계약 종료일', align: 'center', width: 130 },
    { key: 'status', title: '계약 상태', align: 'center', width: 110, renderCell: (row) => displayStatus(row.status) },
  ];
  if (hasPermission('TASK', 'READ')) {
    columns.push({ key: 'renewalLeadDays', title: '갱신 알림', align: 'center', width: 135,
      renderCell: (row) => row.renewalLeadDays == null ? null : (
        <Tag color={row.renewalLeadDays <= 7 ? 'volcano' : 'gold'} title={row.renewalDueDate ?? undefined}>
          종료 {row.renewalLeadDays}일 전
        </Tag>
      ),
    });
  }
  if (canReadFinance) {
    columns.push(
      { key: 'revenue', title: '플랫폼 매출', align: 'right', width: 150,
        footerValue: (totals) => formatEducationWon(totals.revenue),
        renderCell: (row) => row.revenueExact == null
          ? row.revenue?.toLocaleString('ko-KR') ?? '미확인'
          : BigInt(row.revenueExact).toLocaleString('ko-KR') },
      { key: 'settlementStatus', title: '정산 상태', align: 'center', width: 110,
        renderCell: (row) => displayStatus(row.settlementStatus) },
    );
  }

  if (canUpdate || canReadFinance) {
    columns.push({ key: 'actions', title: '관리', align: 'center', width: 175,
      renderCell: (row) => <Space>
        {canUpdate && <Button size="small" onClick={() => setEditor({ contractId: row.id })}>수정</Button>}
        {canReadFinance && <Button size="small" onClick={() => setBillingContract(row.id)}>청구·입금</Button>}
      </Space>,
    });
  }

  return <>
    {error && <Alert type="error" showIcon message={error}
      action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
    <CommonDataGrid menuKey="platform-contracts" historyType={organizationId ? 'organization-history' : undefined}
      canDownload={hasPermission('PLATFORM_CONTRACT', 'DOWNLOAD') && (!organizationId || hasPermission('ORGANIZATION_HISTORY', 'DOWNLOAD'))}
      onExportCsv={onExportCsv}
      printFilters={[search && `검색어 ${search}`, year != null && `${year}년`]}
      columns={columns} rows={result?.rows ?? []}
      totals={result?.totals} missingCounts={result?.missingCounts}
      totalCount={result?.totalCount ?? 0} page={page} pageSize={pageSize} sort="businessYear,desc"
      keyword={keyword} loading={loading} loadFailed={!!error} onKeywordChange={setKeyword}
      onSearchSubmit={() => { setSearch(keyword.trim()); setPage(1); }}
      onPageChange={setPage} onPageSizeChange={(size) => { setPageSize(size); setPage(1); }}
      onSortChange={() => undefined}
      actions={!organizationId && <Space wrap>
        {hasPermission('PLATFORM_PRODUCT', 'READ') &&
          <Button onClick={() => setProductManager(true)}>상품 관리</Button>}
        {hasPermission('PLATFORM_CONTRACT', 'CREATE') &&
          <Button type="primary" onClick={() => setEditor({})}>플랫폼 계약 등록</Button>}
      </Space>}
      filters={<InputNumber aria-label="계약 연도" placeholder="전체 연도" value={year}
        min={2000} max={2200} precision={0} onChange={(value) => { setYear(value); setPage(1); }} />}
    />
    {billingContract && <PlatformBillingModal contractId={billingContract}
      canRegister={!organizationId && hasPermission('PLATFORM_BILLING', 'CREATE')}
      canAdjust={!organizationId && hasPermission('PLATFORM_BILLING', 'UPDATE')}
      onClose={() => setBillingContract(undefined)} />}
    {productManager && <PlatformProductModal canCreate={hasPermission('PLATFORM_PRODUCT', 'CREATE')}
      canUpdate={hasPermission('PLATFORM_PRODUCT', 'UPDATE')} onClose={() => setProductManager(false)}
      onChanged={() => setRefresh((value) => value + 1)} />}
    {editor && <PlatformContractModal contractId={editor.contractId} canReadFinance={canReadFinance}
      initialYear={year ?? currentYear} onClose={() => setEditor(undefined)} onSaved={(savedYear, created) => {
        setEditor(undefined);
        if (created) { setYear(savedYear); setKeyword(''); setSearch(''); setPage(1); }
        setRefresh((value) => value + 1);
      }} />}
  </>;
}
