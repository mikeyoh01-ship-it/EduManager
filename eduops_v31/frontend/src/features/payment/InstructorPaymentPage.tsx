import { useEffect, useState } from 'react';
import { Alert, Button, InputNumber, Select, Space } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CommonDataGrid, type GridColumnMeta } from '../../components/CommonDataGrid/CommonDataGrid';
import type { ApiPageResponse } from '../../types/api';
import { InstructorPaymentDraftModal } from './InstructorPaymentDraftModal';
import { InstructorPaymentReviewModal } from './InstructorPaymentReviewModal';
import { InstructorPaymentWorkflowModal, type EditablePayment, type PaymentAction } from './InstructorPaymentWorkflowModal';

interface PaymentRow extends EditablePayment {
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
  netExpected: string | null;
  sourceNet: string | null;
  actualPaid: string | null;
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
  ['baseFee', '기본금액'], ['materialFee', '교안비'], ['reimbursedAmount', '실비'], ['withholdingBase', '과세대상'],
  ['vatAmount', 'VAT'], ['withholdingTax', '원천징수액'], ['netExpected', '실지급 예정액'],
  ['sourceNet', '원본 실지급액'], ['actualPaid', '실제 지급액'],
] as const;
const subtotalKeys = ['baseFee', 'materialFee', 'reimbursedAmount'] as const;

function formatAmount(value: unknown) {
  if (typeof value !== 'string') return '미확인';
  const [integer, fraction] = value.replace(/^-/, '').split('.');
  const sign = value.startsWith('-') ? '-' : '';
  return `${sign}${BigInt(integer).toLocaleString('ko-KR')}${fraction === undefined ? '' : `.${fraction}`}`;
}

export function InstructorPaymentPage({ organizationId }: { organizationId?: string }) {
  const { user, hasPermission } = useAuth();
  const canReadFinance = hasPermission('INSTRUCTOR_PAYMENT', 'READ_FINANCE');
  const [year, setYear] = useState<number | null>(user?.businessYear ?? null);
  const [season, setSeason] = useState<string | undefined>(user?.seasonCode);
  const [keyword, setKeyword] = useState('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);
  const [result, setResult] = useState<ApiPageResponse<PaymentRow>>();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [reviewEditor, setReviewEditor] = useState<{ paymentId: string; mode: 'tax' | 'account' }>();
  const [workflow, setWorkflow] = useState<{ payment: PaymentRow; action: PaymentAction }>();
  const [creating, setCreating] = useState(false);
  const [refresh, setRefresh] = useState(0);

  useEffect(() => {
    const abort = new AbortController();
    const params = new URLSearchParams({ page: String(page), size: String(size), keyword: search });
    if (year !== null) params.set('year', String(year));
    if (season) params.set('season', season);
    if (organizationId) params.set('organizationId', organizationId);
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
        setResult(data);
      })
      .catch((cause: unknown) => {
        if (!abort.signal.aborted) setError(cause instanceof ApiClientError ? cause.message : '강사료 지급현황을 불러오지 못했습니다.');
      })
      .finally(() => { if (!abort.signal.aborted) setLoading(false); });
    return () => abort.abort();
  }, [page, size, search, year, season, refresh, organizationId]);

  const columns: GridColumnMeta<PaymentRow>[] = [
    { key: 'businessYear', title: '연도', align: 'center', width: 95 },
    { key: 'seasonCode', title: '분기', align: 'center', width: 95, renderCell: (row) => seasons[row.seasonCode] ?? row.seasonCode },
    { key: 'paymentKind', title: '지급구분', align: 'left', width: 110 },
    { key: 'organizationName', title: '기관', align: 'left', width: 160 },
    { key: 'purpose', title: '지급사유', align: 'left', width: 180 },
    { key: 'payeeName', title: '지급대상', align: 'left', width: 140 },
    { key: 'courseName', title: '교육', align: 'left', width: 160 },
    { key: 'originalPeriod', title: '강의기간', align: 'center', width: 205, renderCell: (row) =>
      row.originalPeriod || [row.lectureStartDate, row.lectureEndDate].filter(Boolean).join(' ~ ') || '미확인' },
    { key: 'taxMode', title: '세무구분', align: 'center', width: 125, renderCell: (row) => taxes[row.taxMode] ?? row.taxMode },
  ];
  if (canReadFinance) {
    for (const [key, title] of amounts) {
      columns.push({ key, title, align: 'right', width: 130, renderCell: (row) => formatAmount(row[key]),
        ...(subtotalKeys.some((field) => field === key) ? { footerValue: (totals: Record<string, unknown>) => (
          <span title={`미확인 ${result?.missingCounts[key] ?? 0}건`}>{formatAmount(totals[key])}</span>
        ) } : {}),
      });
    }
  }
  columns.push({ key: 'status', title: '상태', align: 'center', width: 105, renderCell: (row) => statuses[row.status] ?? row.status });
  if (canReadFinance) columns.push({ key: 'paidDate', title: '지급일', align: 'center', width: 120 });
  columns.push({ key: 'note', title: '비고', align: 'left', width: 160 });
  const canEdit = hasPermission('INSTRUCTOR_PAYMENT', 'UPDATE');
  const canSubmit = hasPermission('INSTRUCTOR_PAYMENT', 'SUBMIT');
  const canReview = canReadFinance && hasPermission('INSTRUCTOR_PAYMENT', 'REVIEW');
  const canLinkAccount = canReview && hasPermission('PAYEE_SECURE', 'LINK');
  const canApprove = canReadFinance && hasPermission('INSTRUCTOR_PAYMENT', 'APPROVE');
  if (!organizationId && (canEdit || canSubmit || canReview || canApprove)) {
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
    </Space> });
  }

  return <>
    {error && <Alert type="error" showIcon message={error}
      action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
    <CommonDataGrid menuKey="instructor-payments" historyType={organizationId ? 'organization-history' : undefined}
      columns={columns} rows={result?.rows ?? []}
      totalCount={result?.totalCount ?? 0} totals={result?.totals} page={page} pageSize={size} sort="businessYear,desc"
      keyword={keyword} loading={loading} loadFailed={!!error} onKeywordChange={setKeyword}
      onSearchSubmit={() => { setSearch(keyword.trim()); setPage(1); }}
      onPageChange={setPage} onPageSizeChange={(value) => { setSize(value); setPage(1); }} onSortChange={() => undefined}
      filters={<Space wrap>
        <InputNumber aria-label="업무연도" placeholder="전체 연도" value={year} min={2000} max={2200}
          precision={0} onChange={(value) => { setYear(value); setPage(1); }} />
        <Select aria-label="분기" placeholder="전체 분기" allowClear value={season} style={{ width: 115 }}
          options={Object.entries(seasons).map(([value, label]) => ({ value, label }))}
          onChange={(value) => { setSeason(value); setPage(1); }} />
      </Space>}
      actions={!organizationId && hasPermission('INSTRUCTOR_PAYMENT', 'CREATE') &&
        <Button type="primary" onClick={() => setCreating(true)}>지급 초안 등록</Button>}
    />
    {reviewEditor && <InstructorPaymentReviewModal {...reviewEditor}
      onClose={() => setReviewEditor(undefined)} onStale={() => setRefresh((value) => value + 1)}
      onSaved={() => { setReviewEditor(undefined); setRefresh((value) => value + 1); }} />}
    {workflow && <InstructorPaymentWorkflowModal {...workflow} canReadFinance={canReadFinance}
      onClose={() => setWorkflow(undefined)} onStale={() => setRefresh((value) => value + 1)}
      onSaved={() => { setWorkflow(undefined); setRefresh((value) => value + 1); }} />}
    {creating && <InstructorPaymentDraftModal canReadFinance={canReadFinance} onClose={() => setCreating(false)}
      onSaved={(businessYear, seasonCode) => {
        setCreating(false);
        setYear(businessYear);
        setSeason(seasonCode);
        setKeyword('');
        setSearch('');
        setPage(1);
        setRefresh((value) => value + 1);
      }} />}
  </>;
}
