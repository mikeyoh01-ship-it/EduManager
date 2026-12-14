import { useEffect, useState } from 'react';
import { Alert, Button, InputNumber, Space } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CommonDataGrid, type GridColumnMeta } from '../../components/CommonDataGrid/CommonDataGrid';
import { useGridCsv } from '../../components/CommonDataGrid/useGridCsv';
import type { ApiPageResponse } from '../../types/api';
import { BookOrderCreateModal } from './BookOrderCreateModal';
import { BookOrderDraftModal, type BookOrderDraft } from './BookOrderDraftModal';
import { BookOrderItemsModal } from './BookOrderItemsModal';
import { BookPaymentModal } from './BookPaymentModal';
import { BookReturnModal } from './BookReturnModal';
import { BookShipmentModal } from './BookShipmentModal';

interface BookOrderRow extends BookOrderDraft {
  id: string;
  businessYear: number;
  seasonCode: string;
  organizationName: string;
  courseName: string | null;
  bookTitle: string | null;
  quantity: number | null;
  unitPrice: number | null;
  amount: number | null;
  supplierName: string | null;
  shippedDate: string | null;
  status: string;
}

const currentYear = Number(new Intl.DateTimeFormat('en', { timeZone: 'Asia/Seoul', year: 'numeric' }).format(new Date()));
const seasons: Record<string, string> = {
  WINTER: '동계', FIRST_HALF: '상반기', SUMMER: '하계', SECOND_HALF: '하반기', UNCLASSIFIED: '미분류',
};
const statuses: Record<string, string> = { DRAFT: '초안', CONFIRMED: '확정', CANCELLED: '취소', UNKNOWN: '미확인' };

export function BookOrderPage({ organizationId }: { organizationId?: string }) {
  const { hasPermission } = useAuth();
  const canUpdate = !organizationId && hasPermission('BOOK_ORDER', 'UPDATE');
  const canReadFinance = hasPermission('BOOK_ORDER', 'READ_FINANCE');
  const canDownload = hasPermission('BOOK_ORDER', 'DOWNLOAD') && (!organizationId || hasPermission('ORGANIZATION_HISTORY', 'DOWNLOAD'));
  const [result, setResult] = useState<ApiPageResponse<BookOrderRow>>();
  const { rememberQuery, onExportCsv } = useGridCsv('/api/book-orders');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [keyword, setKeyword] = useState('');
  const [search, setSearch] = useState('');
  const [year, setYear] = useState<number | null>(currentYear);
  const [orderYear, setOrderYear] = useState<number | null>(null);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [creating, setCreating] = useState(false);
  const [editingItems, setEditingItems] = useState<string>();
  const [editing, setEditing] = useState<BookOrderDraft>();
  const [shipping, setShipping] = useState<{ id: string; confirmed: boolean }>();
  const [returning, setReturning] = useState<BookOrderRow>();
  const [paying, setPaying] = useState<string>();
  const [refresh, setRefresh] = useState(0);

  useEffect(() => {
    const request = new AbortController();
    const params = new URLSearchParams({ page: String(page), size: String(pageSize), keyword: search });
    if (year !== null) params.set('year', String(year));
    if (orderYear !== null) params.set('orderYear', String(orderYear));
    if (organizationId) params.set('organizationId', organizationId);
    setLoading(true);
    setError('');
    setResult(undefined);
    apiRequest<ApiPageResponse<BookOrderRow>>(`/api/book-orders?${params}`, { signal: request.signal })
      .then((data) => { if (!request.signal.aborted) { rememberQuery(params); setResult(data); } })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) {
          setError(cause instanceof ApiClientError ? cause.message : '교재 주문을 불러오지 못했습니다.');
        }
      })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [page, pageSize, search, year, orderYear, refresh, organizationId]);

  const columns: GridColumnMeta<BookOrderRow>[] = [
    { key: 'businessYear', title: '업무연도', align: 'center', width: 100 },
    { key: 'seasonCode', title: '분기', align: 'center', width: 95, renderCell: (row) => seasons[row.seasonCode] ?? row.seasonCode },
    { key: 'organizationName', title: '기관', align: 'left', width: 170 },
    { key: 'courseName', title: '과정', align: 'left', width: 180 },
    { key: 'bookTitle', title: '도서', align: 'left', width: 200 },
    { key: 'quantity', title: '부수', align: 'right', width: 90 },
  ];
  if (canReadFinance) {
    columns.push(
      { key: 'unitPrice', title: '주문 단가', align: 'right', width: 120,
        renderCell: (row) => row.unitPrice?.toLocaleString('ko-KR') ?? '미확인' },
      { key: 'amount', title: '품목 주문액', align: 'right', width: 130,
        renderCell: (row) => row.amount?.toLocaleString('ko-KR') ?? '미확인' },
    );
  }
  columns.push(
    { key: 'orderDate', title: '주문일', align: 'center', width: 120 },
    { key: 'supplierName', title: '공급처', align: 'left', width: 150 },
    { key: 'shippedDate', title: '최근 출고일', align: 'center', width: 120 },
    { key: 'status', title: '주문 상태', align: 'center', width: 110, renderCell: (row) => statuses[row.status] ?? row.status },
    { key: 'note', title: '비고', align: 'left', width: 180 },
  );
  columns.push({ key: 'actions', title: '관리', align: 'center', width: 380,
    renderCell: (row) => <Space>
      {canUpdate && row.status === 'DRAFT' && <Button size="small" onClick={() => setEditing(row)}>수정</Button>}
      <Button size="small" onClick={() => setShipping({ id: row.orderId, confirmed: row.status === 'CONFIRMED' })}>출고 이력</Button>
      <Button size="small" onClick={() => setReturning(row)}>반품 이력</Button>
      {canReadFinance && <Button size="small" onClick={() => setPaying(row.orderId)}>결제 이력</Button>}
      {canUpdate && canReadFinance && row.status === 'DRAFT' &&
        <Button size="small" onClick={() => setEditingItems(row.orderId)}>품목 수정</Button>}
    </Space>,
  });

  const netBookCost = result?.totals?.netBookCost;
  return <>
    {canReadFinance && typeof netBookCost === 'string' && (
      <p className={canDownload && !loading && !error ? undefined : 'edu-no-print'}>검색 결과 순교재비 합계 <strong>{BigInt(netBookCost).toLocaleString('ko-KR')}원</strong></p>
    )}
    {error && <Alert type="error" showIcon message={error}
      action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
    <CommonDataGrid menuKey="book-orders" historyType={organizationId ? 'organization-history' : undefined}
      canDownload={canDownload} totals={canReadFinance ? result?.totals : undefined}
      onExportCsv={onExportCsv}
      printFilters={[search && `검색어 ${search}`, year != null && `업무연도 ${year}`, orderYear != null && `주문일 연도 ${orderYear}`]}
      columns={columns} rows={result?.rows ?? []}
      totalCount={result?.totalCount ?? 0} page={page} pageSize={pageSize} sort="businessYear,desc"
      keyword={keyword} loading={loading} loadFailed={!!error} onKeywordChange={setKeyword}
      onSearchSubmit={() => { setSearch(keyword.trim()); setPage(1); }}
      onPageChange={setPage} onPageSizeChange={(size) => { setPageSize(size); setPage(1); }}
      onSortChange={() => undefined}
      actions={!organizationId && hasPermission('BOOK_ORDER', 'CREATE') && (
        <Button type="primary" onClick={() => setCreating(true)}>교재 주문 등록</Button>
      )}
      filters={<Space wrap>
        <label>업무연도 <InputNumber aria-label="업무연도" placeholder="전체" value={year}
          min={2000} max={2200} precision={0} onChange={(value) => { setYear(value); setPage(1); }} /></label>
        <label>주문일 연도 <InputNumber aria-label="주문일 연도" placeholder="전체" value={orderYear}
          min={2000} max={2200} precision={0} onChange={(value) => { setOrderYear(value); setPage(1); }} /></label>
      </Space>}
    />
    {creating && <BookOrderCreateModal onClose={() => setCreating(false)} onCreate={(businessYear) => {
      setCreating(false);
      setYear(businessYear);
      setOrderYear(null);
      setKeyword('');
      setSearch('');
      setPage(1);
      setRefresh((value) => value + 1);
    }} />}
    {editingItems && <BookOrderItemsModal orderId={editingItems} onClose={() => setEditingItems(undefined)}
      onSaved={() => { setEditingItems(undefined); setRefresh((value) => value + 1); }}
      onStale={() => setRefresh((value) => value + 1)} />}
    {editing && <BookOrderDraftModal draft={editing} onClose={() => setEditing(undefined)}
      onSaved={() => { setEditing(undefined); setRefresh((value) => value + 1); }}
      onStale={() => setRefresh((value) => value + 1)} />}
    {shipping && <BookShipmentModal orderId={shipping.id} canRegister={canUpdate && shipping.confirmed}
      onClose={() => setShipping(undefined)} onSaved={() => setRefresh((value) => value + 1)} />}
    {paying && <BookPaymentModal orderId={paying} canUpdate={canUpdate} onClose={() => setPaying(undefined)} />}
    {returning && <BookReturnModal orderId={returning.orderId} canReadFinance={canReadFinance}
      canRegister={canUpdate && canReadFinance && returning.status === 'CONFIRMED'}
      item={returning.quantity === null ? undefined : {
        id: returning.id, title: returning.bookTitle ?? '미확인', quantity: returning.quantity,
      }} onClose={() => setReturning(undefined)} onSaved={() => setRefresh((value) => value + 1)} />}
  </>;
}
