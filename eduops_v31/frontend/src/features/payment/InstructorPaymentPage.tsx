import { useEffect, useState } from 'react';
import { comparedAmount, formatAmount, transferBalance } from './paymentAmounts';
import { Alert, Button, Checkbox, InputNumber, Select, Space } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CommonDataGrid, type GridColumnMeta } from '../../components/CommonDataGrid/CommonDataGrid';
import { useGridCsv } from '../../components/CommonDataGrid/useGridCsv';
import type { ApiPageResponse } from '../../types/api';
import { InstructorPaymentDraftModal } from './InstructorPaymentDraftModal';
import { InstructorBatchModal } from './InstructorBatchModal';
import { InstructorPaymentReviewModal } from './InstructorPaymentReviewModal';
import { InstructorTransferHistory } from './InstructorTransferHistory';
import { InstructorTaxRemittance } from './InstructorTaxRemittance';
import { InstructorPaymentWorkflowModal, type EditablePayment, type PaymentAction } from './InstructorPaymentWorkflowModal';

const defaultSort = 'businessYear,desc';

export interface PaymentRow extends EditablePayment {
  batchNo: number | null;
  ownRequest: boolean;
  businessYear: number;
  seasonCode: string;
  organizationName: string;
  courseName: string | null;
  originalPeriod: string | null;
  lectureStartDate: string | null;
  lectureEndDate: string | null;
  taxMode: string;
  status: string;
  paidDate: string | null;
  withholdingBase: string | null;
  vatAmount: string | null;
  withholdingTax: string | null;
}

const seasons: Record<string, string> = {
  WINTER: '동계', FIRST_HALF: '상반기', SUMMER: '하계', SECOND_HALF: '하반기', UNCLASSIFIED: '미분류',
};
const taxes: Record<string, string> = {
  PERSON_33: '개인 3.3%', PERSON_88: '개인 8.8%', VAT_EXTRA: 'VAT 별도',
  VAT_INCLUDED: 'VAT 포함', EXEMPT: '면세', REVIEW: '검토 필요',
};
const statuses: Record<string, string> = {
  DRAFT: '초안', SUBMITTED: '요청', REVIEWED: '검토', APPROVED: '승인',
  PARTIAL: '부분 지급', PAID: '지급 완료', REVERSED: '취소·정정', REVIEW_REQUIRED: '검토 필요',
};
const amounts = [
  ['baseFee', '기본금액'], ['materialFee', '교안비'], ['otherAmount', '기타비용'],
  ['reimbursedAmount', '실비'], ['withholdingBase', '과세대상'],
  ['vatAmount', 'VAT'], ['withholdingTax', '원천징수액'], ['netExpected', '실지급 예정액'],
  ['sourceNet', '원본 실지급액'], ['actualPaid', '실제 지급액'],
] as const;

export function InstructorPaymentPage({ organizationId }: { organizationId?: string }) {
  const { user, hasPermission } = useAuth();
  const canReadFinance = hasPermission('INSTRUCTOR_PAYMENT', 'READ_FINANCE');
  const [year, setYear] = useState<number | null>(user?.businessYear ?? null);
  const [season, setSeason] = useState<string | undefined>(user?.seasonCode);
  const [status, setStatus] = useState('all');
  const [batchNo, setBatchNo] = useState<number | null>(null);
  const [batchRows, setBatchRows] = useState<PaymentRow[]>();
  const [batchMessage, setBatchMessage] = useState('');
  const [taxMode, setTaxMode] = useState('all');
  const [mismatchOnly, setMismatchOnly] = useState(false);
  const [missingAmount, setMissingAmount] = useState<typeof amounts[number][0]>();
  const missingTitle = amounts.find(([key]) => key === missingAmount)?.[1];
  const [keyword, setKeyword] = useState('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(1);
  const [sort, setSort] = useState(defaultSort);
  const [size, setSize] = useState(20);
  const [result, setResult] = useState<ApiPageResponse<PaymentRow>>();
  const { rememberQuery, onExportCsv } = useGridCsv('/api/instructor-payments');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [reviewEditor, setReviewEditor] = useState<{ paymentId: string; mode: 'tax' | 'account' }>();
  const [workflow, setWorkflow] = useState<{ payment: PaymentRow; action: PaymentAction }>();
  const [creating, setCreating] = useState(false);
  const [history, setHistory] = useState<PaymentRow>();
  const [taxPayment, setTaxPayment] = useState<PaymentRow>();
  const [refresh, setRefresh] = useState(0);

  function resetFilters(businessYear: number | null, seasonCode: string | undefined) {
    setYear(businessYear);
    setSeason(seasonCode);
    setStatus('all');
    setBatchNo(null);
    setBatchMessage('');
    setTaxMode('all');
    setMismatchOnly(false);
    setMissingAmount(undefined);
    setKeyword('');
    setSearch('');
    setPage(1);
  }

  useEffect(() => {
    const abort = new AbortController();
    const params = new URLSearchParams({ page: String(page), size: String(size), keyword: search });
    if (year !== null) params.set('year', String(year));
    if (season) params.set('season', season);
    if (organizationId) params.set('organizationId', organizationId);
    if (status !== 'all') params.set('status', status);
    if (canReadFinance && batchNo != null) params.set('batchNo', String(batchNo));
    if (taxMode !== 'all') params.set('taxMode', taxMode);
    if (canReadFinance && mismatchOnly) params.set('mismatchOnly', 'true');
    if (canReadFinance && missingAmount) params.set('missingAmount', missingAmount);
    if (sort !== defaultSort) params.set('sort', sort);
    setLoading(true);
    setResult(undefined);
    setError('');
    apiRequest<ApiPageResponse<PaymentRow>>(`/api/instructor-payments?${params}`, { signal: abort.signal })
      .then((data) => {
        if (abort.signal.aborted) return;
        const lastPage = size === 0 ? 1 : Math.max(1, Math.ceil(data.totalCount / size));
        if (page > lastPage) {
          setPage(lastPage);
          return;
        }
        rememberQuery(params);
        setResult(data);
      })
      .catch((cause: unknown) => {
        if (!abort.signal.aborted) setError(cause instanceof ApiClientError ? cause.message : '강사료 지급현황을 불러오지 못했습니다.');
      })
      .finally(() => { if (!abort.signal.aborted) setLoading(false); });
    return () => abort.abort();
  }, [page, size, search, year, season, status, batchNo, taxMode, mismatchOnly, missingAmount, canReadFinance, refresh, organizationId, sort]);

  const columns: GridColumnMeta<PaymentRow>[] = [
    { key: 'businessYear', title: '연도', align: 'center', sortable: true, width: 95 },
    { key: 'seasonCode', title: '분기', align: 'center', sortable: true, width: 95, renderCell: (row) => seasons[row.seasonCode] ?? row.seasonCode },
    { key: 'paymentKind', title: '지급구분', align: 'left', sortable: true, width: 110 },
    { key: 'organizationName', title: '기관', align: 'left', sortable: true, width: 160 },
    { key: 'purpose', title: '지급사유', align: 'left', sortable: true, width: 180 },
    { key: 'payeeName', title: '지급대상', align: 'left', sortable: true, width: 140 },
    { key: 'courseName', title: '교육', align: 'left', sortable: true, width: 160 },
    { key: 'originalPeriod', title: '강의기간', align: 'center', width: 205, renderCell: (row) =>
      row.originalPeriod || [row.lectureStartDate, row.lectureEndDate].filter(Boolean).join(' ~ ') || '미확인' },
    { key: 'taxMode', title: '세무구분', align: 'center', sortable: true, width: 125, renderCell: (row) => taxes[row.taxMode] ?? row.taxMode },
  ];
  if (canReadFinance) {
    for (const [key, title] of amounts) {
      columns.push({ key, title, align: 'right', sortable: true, width: key === 'sourceNet' || key === 'actualPaid' ? 190 : 130,
        renderCell: (row) => key === 'actualPaid' && row.status === 'PARTIAL' && row.actualPaid != null
          ? <>{formatAmount(row.actualPaid)}<div>잔액 {formatAmount(transferBalance(row.netExpected, row.actualPaid)?.toString())}</div></>
          : key === 'sourceNet' || (key === 'actualPaid' && row.status === 'PAID')
          ? comparedAmount(row[key], row.netExpected) : formatAmount(row[key]),
        footerValue: (totals) => {
          const missing = result?.missingCounts?.[key] ?? 0;
          const label = `미확인 ${missing.toLocaleString('ko-KR')}건`;
          return <><span>{formatAmount(totals[key])}</span>
            {missing > 0 && <div className="edu-unconfirmed">
              {missingAmount ? label : <Button type="link" size="small" disabled={loading}
                aria-label={`${title} ${label} 보기`}
                onClick={() => { setMissingAmount(key); setPage(1); }}>{label}</Button>}
            </div>}
          </>;
        },
      });
    }
  }
  columns.push({ key: 'status', title: '상태', align: 'center', sortable: true, width: 105, renderCell: (row) => statuses[row.status] ?? row.status });
  if (canReadFinance) columns.push({ key: 'batchNo', title: '지급 차수', align: 'center', width: 100,
    renderCell: row => row.batchNo == null ? '—' : row.batchNo + '차' });
  if (canReadFinance) columns.push({ key: 'paidDate', title: '지급일', align: 'center', sortable: true, width: 120 });
  columns.push({ key: 'note', title: '비고', align: 'left', width: 160 });
  const canEdit = hasPermission('INSTRUCTOR_PAYMENT', 'UPDATE');
  const canSubmit = hasPermission('INSTRUCTOR_PAYMENT', 'SUBMIT');
  const canReview = canReadFinance && hasPermission('INSTRUCTOR_PAYMENT', 'REVIEW');
  const canLinkAccount = canReview && hasPermission('PAYEE_SECURE', 'LINK');
  const canApprove = canReadFinance && hasPermission('INSTRUCTOR_PAYMENT', 'APPROVE');
  const candidates = canApprove && !organizationId ? result?.rows.filter(row =>
    row.status === 'REVIEWED' && !row.ownRequest && row.batchNo == null) ?? [] : [];
  const canConfirm = canReadFinance && hasPermission('INSTRUCTOR_PAYMENT', 'CONFIRM_TRANSFER');
  const canReverse = canReadFinance && hasPermission('INSTRUCTOR_PAYMENT', 'REVERSE');
  if (!organizationId && (canEdit || canSubmit || canReadFinance)) {
    columns.push({ key: 'actions', title: '관리', align: 'center', width: 255, renderCell: (payment) => <Space wrap>
      {payment.status === 'DRAFT' && canEdit &&
        <Button size="small" onClick={() => setWorkflow({ payment, action: 'edit' })}>수정</Button>}
      {payment.status === 'DRAFT' && payment.ownRequest && canSubmit &&
        <Button size="small" onClick={() => setWorkflow({ payment, action: 'submit' })}>제출</Button>}
      {(payment.status === 'SUBMITTED' || payment.status === 'REVIEWED') && canReview &&
        <Button size="small" onClick={() => setReviewEditor({ paymentId: payment.id, mode: 'tax' })}>세무 결과</Button>}
      {(payment.status === 'SUBMITTED' || payment.status === 'REVIEWED') && canLinkAccount &&
        <Button size="small" onClick={() => setReviewEditor({ paymentId: payment.id, mode: 'account' })}>계좌 버전</Button>}
      {payment.status === 'SUBMITTED' && canReview &&
        <Button size="small" onClick={() => setWorkflow({ payment, action: 'review' })}>검토 완료</Button>}
      {payment.status === 'REVIEWED' && !payment.ownRequest && canApprove &&
        <Button size="small" onClick={() => setWorkflow({ payment, action: 'approve' })}>승인</Button>}
      {canConfirm && payment.status === 'APPROVED' && payment.actualPaid == null && !payment.paidDate &&
        <Button size="small" onClick={() => setWorkflow({ payment, action: 'confirm-transfer' })}>이체 확인</Button>}
      {canConfirm && payment.status === 'PARTIAL' && payment.actualPaid != null && !payment.paidDate &&
        transferBalance(payment.netExpected, payment.actualPaid) != null &&
        <Button size="small" onClick={() => setWorkflow({ payment, action: 'confirm-transfer' })}>추가 이체 확인</Button>}
      {canReadFinance && ['APPROVED', 'PARTIAL', 'PAID', 'REVERSED'].includes(payment.status) &&
        <Button size="small" onClick={() => setHistory(payment)}>이체 이력</Button>}
      {canReadFinance && ['APPROVED', 'PARTIAL', 'PAID', 'REVERSED'].includes(payment.status) &&
        <Button size="small" onClick={() => setTaxPayment(payment)}>신고·납부</Button>}
    </Space> });
  }

  return <>
    {batchMessage && canApprove && <Alert type="success" showIcon closable message={batchMessage}
      onClose={() => setBatchMessage('')} />}
    {batchRows && canApprove && !organizationId && <InstructorBatchModal rows={batchRows} seasons={seasons}
      onClose={() => setBatchRows(undefined)}
      onRefresh={() => { setBatchRows(undefined); setRefresh(value => value + 1); }}
      onApproved={(period, number, count) => {
        setBatchRows(undefined);
        setBatchMessage(`${period} ${number}차 · ${count}건 승인 완료. 이체 확인은 별도로 진행하세요.`);
        setRefresh(value => value + 1);
      }} />}
    {error && <Alert type="error" showIcon message={error}
      action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
    <CommonDataGrid menuKey="instructor-payments" historyType={organizationId ? 'organization-history' : undefined}
      canDownload={hasPermission('INSTRUCTOR_PAYMENT', 'DOWNLOAD') && (!organizationId || hasPermission('ORGANIZATION_HISTORY', 'DOWNLOAD'))}
      onExportCsv={onExportCsv}
      printFilters={[search && `검색어 ${search}`, year != null && `${year}년`, season && seasons[season],
        status !== 'all' && statuses[status], taxMode !== 'all' && taxes[taxMode],
        canReadFinance && batchNo != null && `${batchNo}차`, canReadFinance && mismatchOnly && '금액 불일치',
        canReadFinance && missingTitle && `${missingTitle} 미확인`]}
      columns={columns} rows={result?.rows ?? []}
      totalCount={result?.totalCount ?? 0} totals={result?.totals} page={page} pageSize={size} sort={sort}
      keyword={keyword} loading={loading} loadFailed={!!error}
      onKeywordChange={(value) => {
        setKeyword(value);
        if (search && !value.trim()) {
          setSearch('');
          setPage(1);
        }
      }}
      onSearchSubmit={() => {
        setSearch(keyword.trim());
        setPage(1);
        setRefresh((value) => value + 1);
      }}
      onPageChange={setPage} onPageSizeChange={(value) => { setSize(value); setPage(1); }}
      onSortChange={(value) => { setSort(value); setPage(1); }}
      filters={<Space wrap>
        <InputNumber aria-label="업무연도" placeholder="전체 연도" value={year} min={2000} max={2200}
          precision={0} onChange={(value) => { setYear(value); setPage(1); }} />
        {canReadFinance && <InputNumber aria-label="지급 차수" placeholder="전체 차수" value={batchNo}
          min={1} max={2147483647} precision={0} onChange={value => { setBatchNo(value); setPage(1); }} />}
        <Select aria-label="분기" placeholder="전체 분기" allowClear value={season} style={{ width: 115 }}
          options={Object.entries(seasons).map(([value, label]) => ({ value, label }))}
          onChange={(value) => { setSeason(value); setPage(1); }} />
        <Select aria-label="지급 상태" value={status} style={{ width: 130 }}
          options={[{ value: 'all', label: '전체 상태' },
            ...Object.entries(statuses).map(([value, label]) => ({ value, label }))]}
          onChange={(value) => { setStatus(value); setPage(1); }} />
        <Select aria-label="세무구분" value={taxMode} style={{ width: 150 }}
          options={[{ value: 'all', label: '전체 세무구분' },
            ...Object.entries(taxes).map(([value, label]) => ({ value, label: value === 'REVIEW' ? '세무 검토 필요' : label }))]}
          onChange={(value) => { setTaxMode(value); setPage(1); }} />
        {canReadFinance && <Checkbox checked={mismatchOnly}
          onChange={(event) => { setMismatchOnly(event.target.checked); setPage(1); }}>금액 불일치만</Checkbox>}
        {canReadFinance && missingTitle && <Button size="small" aria-label={`${missingTitle} 미확인 필터 해제`}
          onClick={() => { setMissingAmount(undefined); setPage(1); }}>{missingTitle} 미확인 ×</Button>}
        <Button onClick={() => resetFilters(user?.businessYear ?? null, user?.seasonCode)}>조회 조건 초기화</Button>
      </Space>}
      actions={!organizationId && <Space>
        {canApprove && <Button disabled={loading || !candidates.length}
          onClick={() => { setBatchMessage(''); setBatchRows(candidates); }}>차수 일괄 승인</Button>}
        {hasPermission('INSTRUCTOR_PAYMENT', 'CREATE') &&
          <Button type="primary" onClick={() => setCreating(true)}>지급 초안 등록</Button>}
      </Space>}
    />
    {taxPayment && canReadFinance && !organizationId && <InstructorTaxRemittance payment={taxPayment}
      canRecord={hasPermission('INSTRUCTOR_PAYMENT', 'RECORD_TAX')}
      onClose={() => setTaxPayment(undefined)}
      onRefresh={() => { setTaxPayment(undefined); setRefresh(value => value + 1); }} />}
    {history && canReadFinance && !organizationId && <InstructorTransferHistory payment={history}
      canReverse={canReverse && ['PARTIAL', 'PAID'].includes(history.status)} canConfirm={canConfirm}
      onClose={() => setHistory(undefined)}
      onRefresh={() => { setHistory(undefined); setRefresh(value => value + 1); }} />}
    {reviewEditor && <InstructorPaymentReviewModal {...reviewEditor}
      onClose={() => setReviewEditor(undefined)} onStale={() => setRefresh((value) => value + 1)}
      onSaved={() => { setReviewEditor(undefined); setRefresh((value) => value + 1); }} />}
    {workflow && <InstructorPaymentWorkflowModal {...workflow} canReadFinance={canReadFinance}
      onClose={() => setWorkflow(undefined)} onStale={() => setRefresh((value) => value + 1)}
      onSaved={() => { setWorkflow(undefined); setRefresh((value) => value + 1); }} />}
    {creating && <InstructorPaymentDraftModal canReadFinance={canReadFinance} onClose={() => setCreating(false)}
      onSaved={(businessYear, seasonCode) => {
        setCreating(false);
        resetFilters(businessYear, seasonCode);
        setRefresh((value) => value + 1);
      }} />}
  </>;
}
