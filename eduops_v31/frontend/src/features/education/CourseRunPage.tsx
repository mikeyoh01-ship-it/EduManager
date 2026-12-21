import { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { currentEducationPeriod, educationSeasons } from './educationPeriod';
import { formatEducationWon } from './educationAmounts';
import { educationIssues } from './educationIssues';
import dayjs, { type Dayjs } from 'dayjs';
import utc from 'dayjs/plugin/utc';
import timezone from 'dayjs/plugin/timezone';
import { Alert, Button, Checkbox, DatePicker, Form, Input, InputNumber, Modal, Popconfirm, Select, Space, Tag } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CommonDataGrid, type GridColumnMeta } from '../../components/CommonDataGrid/CommonDataGrid';
import { useGridCsv } from '../../components/CommonDataGrid/useGridCsv';
import type { ApiPageResponse } from '../../types/api';
import { ContractDeadlineModal } from './ContractDeadlineModal';
import { CourseEvidenceModal } from './CourseEvidenceModal';
import { TaskChecklistPage } from '../task/TaskChecklistPage';

const settlements: Record<string, string> = {
  UNKNOWN: '미확인', UNBILLED: '미청구', BILLED: '청구', PARTIAL: '부분 입금', COMPLETE: '정산 완료',
};
const closeChecks = { operationsChecked: '운영', billingChecked: '청구', receiptChecked: '입금', paymentChecked: '지급' };
const documentStatuses: Record<string, string> = {
  UNKNOWN: '미확인', PLANNED: '예정', IN_PROGRESS: '진행', COMPLETE: '완료', COMPLETED: '완료',
  NOT_APPLICABLE: '해당 없음', ISSUED: '발행', SIGNED: '서명 완료', SUBMITTED: '제출',
  UNBILLED: '미청구', BILLED: '청구', PARTIAL: '부분 지급', PAID: '지급 완료', REVERSED: '취소·정정',
  DRAFT: '초안', REVIEWED: '검토', APPROVED: '승인', CANCELLED: '취소', REVIEW_REQUIRED: '검토 필요',
};
function documentStatus(code: string | null) {
  return code?.trim() ? (Object.hasOwn(documentStatuses, code) ? documentStatuses[code] : code) : '미확인';
}
const followUpLabels: Record<string, string> = {
  PLANNED: '예정', IN_PROGRESS: '진행', COMPLETED: '완료', UNKNOWN: '미확인', NOT_APPLICABLE: '해당 없음',
};
interface CourseRun {
  followUpStatus: string | null;
  confirmedBookCost: string | null; paymentLedgerStatus: string | null;
  instructorNames: string | null; ownerName: string | null;
  invoiceStatus: string | null; instructorPaymentStatus: string | null;
  reportStatus: string | null; contractStatus: string | null; performanceCertificateStatus: string | null;
  settlementStatus: string | null;
  id: string; organizationId: string; organizationName: string; courseId: string; revisionId: string;
  courseName: string; businessYear: number; seasonCode: string; startDate: string | null; endDate: string | null;
  scheduleStatus: string; timeSlot: string | null; lectureHours: number | null; headcount: number | null;
  deliveryMode: string | null; textbookNote: string | null; status: string; version: number;
  revenue: number | null; contractedInstructorFee: number | null; plannedBookCost: number | null;
  settlementDelayed: boolean | null;
}
function paymentIssue(row: CourseRun) {
  if (row.paymentLedgerStatus === 'REVIEW_REQUIRED') return '지급 검토가 필요합니다. 지급 예정액과 실제 이체액을 대조하세요.';
  if (row.paymentLedgerStatus && row.paymentLedgerStatus !== 'PAID') {
    return '미지급 또는 부분 지급 건이 있습니다. 지급 완료 후 마감하세요.';
  }
  if (!row.paymentLedgerStatus && ((row.contractedInstructorFee ?? 0) > 0 ||
      (row.instructorPaymentStatus && !['UNKNOWN', 'NOT_APPLICABLE'].includes(row.instructorPaymentStatus)))) {
    return '유효한 지급 원장이 없습니다. 강사료와 지급 정정 이력을 확인하세요.';
  }
  return '';
}
interface Options {
  organizations: { id: string; name: string }[];
  courses: { id: string; revisionId: string; code: string; name: string; defaultHours: number | null }[];
  seasons: { businessYear: number; seasonCode: string; name: string; sortOrder: number }[];
}
interface SessionRow { id: string; runId: string; startAt: string; endAt: string; title: string | null; version: number }
interface AssignmentRow {
  id: string; runId: string; instructorId: string; instructorName: string; primarySkill: string | null;
  feeUnit: string; status: string; version: number; sessionIds: string[];
}
interface AssignmentOptions {
  instructors: { id: string; name: string; primarySkill: string | null }[];
  sessions: { id: string; startAt: string; endAt: string; title: string | null }[];
}
interface Values {
  organizationId: string; courseId: string; revisionId: string; businessYear: number; seasonCode: string;
  dates?: [Dayjs, Dayjs]; timeSlot?: string; lectureHours?: number; headcount?: number;
  scheduleStatus?: string;
}
interface SessionValues { startAt: Dayjs; endAt: Dayjs; title?: string }
interface AssignmentValues { instructorId?: string; sessionIds: string[] }

dayjs.extend(utc);
dayjs.extend(timezone);

function seoulTime(value: string) {
  return dayjs(value).tz('Asia/Seoul');
}

const endpoint = '/api/course-runs';
const defaultSort = 'businessYear,desc';
const statusLabels: Record<string, string> = {
  PROPOSED: '제안', NEGOTIATING: '협의', CONFIRMED: '확정', PREPARING: '준비',
  RUNNING: '진행', ENDED: '종료', CANCELLED: '취소', CLOSED: '마감',
};

export function CourseRunPage({ organizationId }: { organizationId?: string }) {
  const [initialParams] = useSearchParams();
  const currentYear = currentEducationPeriod().year;
  const { hasPermission } = useAuth();
  const canCreate = !organizationId && hasPermission('COURSE_RUN', 'CREATE');
  const canFinance = hasPermission('COURSE_RUN', 'READ_FINANCE');
  const canUpdateRun = !organizationId && hasPermission('COURSE_RUN', 'UPDATE');
  const canReadSchedule = !organizationId && hasPermission('COURSE_RUN', 'READ');
  const canSettle = canReadSchedule && canFinance && hasPermission('COURSE_RUN', 'SETTLE');
  const canApprove = canReadSchedule && canFinance && canUpdateRun && hasPermission('COURSE_RUN', 'APPROVE');
  const canReadDeadlines = !organizationId && hasPermission('TASK', 'READ');
  const [deadlineRun, setDeadlineRun] = useState<CourseRun>();
  const canReadEvidence = !organizationId && hasPermission('ATTACHMENT', 'READ');
  const [evidenceRun, setEvidenceRun] = useState<CourseRun>();
  const [checklistRun, setChecklistRun] = useState<CourseRun>();
  const [result, setResult] = useState<ApiPageResponse<CourseRun>>();
  const { rememberQuery, onExportCsv } = useGridCsv(endpoint);
  const [listError, setListError] = useState('');
  const [options, setOptions] = useState<Options>();
  const [filterOptionsError, setFilterOptionsError] = useState('');
  const [filterOptionsRefresh, setFilterOptionsRefresh] = useState(0);
  const [optionsLoading, setOptionsLoading] = useState(false);
  const [optionsError, setOptionsError] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [saveError, setSaveError] = useState('');
  const [keyword, setKeyword] = useState('');
  const [search, setSearch] = useState('');
  const [year, setYear] = useState<number | undefined>(() => {
    const value = initialParams.get('year');
    if (value === 'all') return undefined;
    return value && /^\d{4}$/.test(value) && Number(value) >= 2000 && Number(value) <= 2200 ? Number(value) : currentYear;
  });
  const [season, setSeason] = useState(() => {
    const value = initialParams.get('season');
    return educationSeasons.find((option) => option.value === value)?.value ?? 'all';
  });
  const [settlementDelayedOnly, setSettlementDelayedOnly] = useState(() => initialParams.get('settlementDelayedOnly') === 'true');
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [sort, setSort] = useState(defaultSort);
  const [refresh, setRefresh] = useState(0);
  const [open, setOpen] = useState(false);
  const [editing, setEditing] = useState<CourseRun>();
  const [copySource, setCopySource] = useState<CourseRun>();
  const [statusEditor, setStatusEditor] = useState<CourseRun>();
  const [settling, setSettling] = useState(false);
  const [checked, setChecked] = useState<string[]>([]);
  const [nextStatus, setNextStatus] = useState('');
  const closing = !settling && nextStatus === 'CLOSED';
  const readPayments = canFinance && hasPermission('INSTRUCTOR_PAYMENT', 'READ') && hasPermission('INSTRUCTOR_PAYMENT', 'READ_FINANCE');
  const readBooks = canFinance && hasPermission('BOOK_ORDER', 'READ') && hasPermission('BOOK_ORDER', 'READ_FINANCE');
  const issueOptions = educationIssues.filter(({ source }) => canFinance &&
    (source === 'COURSE_RUN' || (source === 'BOOK_ORDER' ? readBooks : readPayments)));
  const [issue, setIssue] = useState<string>(() => initialParams.get('issue') ?? '');
  const selectedIssue = issueOptions.find(option => option.value === issue);
  const [mine, setMine] = useState(() => initialParams.get('mine') === 'true');
  const followUp = selectedIssue?.value === 'UNSETTLED' ? '입금' : selectedIssue?.value === 'UNPAID' ? '강사료 지급' : '';
  const closeIssue = closing && statusEditor && readPayments ? paymentIssue(statusEditor) : '';
  const bookDifference = closing && readBooks && statusEditor?.confirmedBookCost != null &&
    Number.isSafeInteger(statusEditor.plannedBookCost) && String(statusEditor.plannedBookCost) !== statusEditor.confirmedBookCost;
  function editStatus(row: CourseRun, settlement: boolean) {
    setError(''); setSaveError(''); setStatusEditor(row); setSettling(settlement); setChecked([]);
    setNextStatus(settlement ? row.settlementStatus ?? 'UNKNOWN' : row.status === 'ENDED' ? 'CLOSED' : '');
  }
  const [saving, setSaving] = useState(false);
  const [createKey, setCreateKey] = useState('');
  const [form] = Form.useForm<Values>();
  const [sessionForm] = Form.useForm<SessionValues>();
  const selectedYear = Form.useWatch('businessYear', form);
  const [sessionRun, setSessionRun] = useState<CourseRun>();
  const [sessions, setSessions] = useState<SessionRow[]>([]);
  const [sessionLoading, setSessionLoading] = useState(false);
  const [sessionSaving, setSessionSaving] = useState(false);
  const [sessionError, setSessionError] = useState('');
  const [sessionLoadError, setSessionLoadError] = useState('');
  const [editingSession, setEditingSession] = useState<SessionRow>();
  const [assignmentRun, setAssignmentRun] = useState<CourseRun>();
  const [assignments, setAssignments] = useState<AssignmentRow[]>([]);
  const [assignmentOptions, setAssignmentOptions] = useState<AssignmentOptions>();
  const [assignmentLoading, setAssignmentLoading] = useState(false);
  const [assignmentSaving, setAssignmentSaving] = useState(false);
  const [assignmentError, setAssignmentError] = useState('');
  const [assignmentLoadError, setAssignmentLoadError] = useState('');
  const [editingAssignment, setEditingAssignment] = useState<AssignmentRow>();
  const [assignmentKey, setAssignmentKey] = useState('');
  const [assignmentForm] = Form.useForm<AssignmentValues>();

  useEffect(() => {
    const controller = new AbortController();
    const params = new URLSearchParams({ page: String(page), size: String(pageSize) });
    if (sort !== defaultSort) params.set('sort', sort);
    if (year != null) params.set('year', String(year));
    if (season !== 'all') params.set('season', season);
    if (search) params.set('keyword', search);
    if (organizationId) params.set('organizationId', organizationId);
    if (canFinance && settlementDelayedOnly) params.set('settlementDelayedOnly', 'true');
    if (selectedIssue) params.set('issue', selectedIssue.value);
    if (mine) params.set('mine', 'true');
    setLoading(true); setListError('');
    apiRequest<ApiPageResponse<CourseRun>>(`${endpoint}?${params}`, { signal: controller.signal })
      .then((data) => {
        if (controller.signal.aborted) return;
        rememberQuery(params);
        setResult(data);
        const lastPage = pageSize === 0 ? 1 : Math.max(1, Math.ceil(data.totalCount / pageSize));
        if (page > lastPage) setPage(lastPage);
      })
      .catch((cause: unknown) => {
        if (controller.signal.aborted) return;
        setResult(undefined);
        setListError(cause instanceof ApiClientError ? cause.message : '교육 목록을 불러오지 못했습니다.');
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [page, pageSize, sort, year, season, search, refresh, canFinance, settlementDelayedOnly, organizationId, selectedIssue, mine]);

  useEffect(() => {
    const request = new AbortController();
    setFilterOptionsError('');
    apiRequest<Options>(`${endpoint}/options`, { signal: request.signal })
      .then((data) => { if (!request.signal.aborted) setOptions(data); })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) {
          setFilterOptionsError(cause instanceof ApiClientError ? cause.message : '교육 연도·분기 선택 목록을 불러오지 못했습니다.');
        }
      });
    return () => request.abort();
  }, [filterOptionsRefresh]);

  function openCreate(source?: CourseRun) {
    setCopySource(source);
    setError('');
    setOpen(true); setEditing(undefined); setSaveError(''); setCreateKey('');
    form.resetFields();
    void loadEditorOptions(true, source);
  }

  async function loadEditorOptions(forCreation: boolean, source?: CourseRun) {
    setOptionsError('');
    setOptionsLoading(true);
    try {
      const data = (!source && options) || await apiRequest<Options>(`${endpoint}/options`);
      setOptions(data);
      if (forCreation) {
        const seasons = data.seasons.filter((item) => item.businessYear === currentYear);
        const currentSeason = currentEducationPeriod().season;
        const selected = seasons.find((item) => item.seasonCode === currentSeason) ?? seasons[0];
        form.setFieldsValue({ businessYear: currentYear, seasonCode: selected?.seasonCode, scheduleStatus: 'UNCONFIRMED' });
        if (source) {
          const course = data.courses.find((item) => item.id === source.courseId);
          const organization = data.organizations.find((item) => item.id === source.organizationId);
          form.setFieldsValue({
            organizationId: organization?.id, courseId: course?.id, revisionId: course?.revisionId,
            timeSlot: source.timeSlot ?? undefined, lectureHours: source.lectureHours ?? course?.defaultHours ?? undefined,
            headcount: source.headcount ?? undefined,
          });
        }
      }
    } catch (cause) {
      setOptionsError(cause instanceof ApiClientError ? cause.message : forCreation
        ? '교육 등록 정보를 불러오지 못했습니다.' : '교육 수정에 필요한 선택 정보를 불러오지 못했습니다.');
    } finally { setOptionsLoading(false); }
  }

  function openEdit(row: CourseRun) {
    setCopySource(undefined);
    setError('');
    setEditing(row); setSaveError(''); setCreateKey(''); setOpen(true);
    form.setFieldsValue({ organizationId: row.organizationId, businessYear: row.businessYear, seasonCode: row.seasonCode,
      dates: row.startDate && row.endDate ? [dayjs(row.startDate), dayjs(row.endDate)] : undefined,
      timeSlot: row.timeSlot ?? '', lectureHours: row.lectureHours ?? undefined, headcount: row.headcount ?? undefined,
      scheduleStatus: row.scheduleStatus });
    void loadEditorOptions(false);
  }

  async function create(values: Values) {
    if (saving || optionsLoading || optionsError) return;
    setSaving(true); setSaveError('');
    const key = createKey || crypto.randomUUID();
    setCreateKey(key);
    try {
      const body = { ...values, startDate: values.dates?.[0]?.format('YYYY-MM-DD'), endDate: values.dates?.[1]?.format('YYYY-MM-DD') };
      delete (body as Partial<Values & { startDate: string; endDate: string }>).dates;
      await apiRequest<CourseRun>(endpoint, { method: 'POST', headers: { 'Idempotency-Key': key }, body: JSON.stringify(body) });
      setOpen(false); setCreateKey(''); setRefresh((value) => value + 1);
    } catch (cause) { setSaveError(cause instanceof ApiClientError ? cause.message : '교육 개설을 등록하지 못했습니다.'); }
    finally { setSaving(false); }
  }

  async function updateDetails(values: Values) {
    if (!editing || saving || optionsLoading || optionsError) return;
    setSaving(true); setSaveError('');
    try {
      const body = { version: editing.version, organizationId: values.organizationId, businessYear: values.businessYear,
        seasonCode: values.seasonCode, startDate: values.dates?.[0]?.format('YYYY-MM-DD'),
        endDate: values.dates?.[1]?.format('YYYY-MM-DD'), scheduleStatus: values.scheduleStatus,
        timeSlot: values.timeSlot, lectureHours: values.lectureHours, headcount: values.headcount };
      await apiRequest<CourseRun>(`${endpoint}/${editing.id}`, { method: 'PUT', body: JSON.stringify(body) });
      setOpen(false); setEditing(undefined); setRefresh((value) => value + 1);
    } catch (cause) {
      if (cause instanceof ApiClientError && cause.code === 'COURSE_RUN_UPDATE_CONFLICT') {
        setOpen(false); setEditing(undefined);
        setError('교육 개설 정보가 변경되었습니다. 최신 목록을 확인해 주세요.');
        setRefresh((value) => value + 1);
      } else setSaveError(cause instanceof ApiClientError ? cause.message : '교육 개설을 수정하지 못했습니다.');
    }
    finally { setSaving(false); }
  }

  async function updateStatus() {
    if (!statusEditor || !nextStatus || saving) return;
    setSaving(true); setSaveError('');
    try {
      const change = settling ? { settlementStatus: nextStatus } : { status: nextStatus,
        ...(closing ? Object.fromEntries(checked.map(key => [key, true])) : {}) };
      await apiRequest<CourseRun>(`${endpoint}/${statusEditor.id}/${settling ? 'settlement' : 'status'}`, {
        method: 'PATCH', body: JSON.stringify({ version: statusEditor.version, ...change }),
      });
      setStatusEditor(undefined); setNextStatus(''); setRefresh((value) => value + 1);
    } catch (cause) {
      if (cause instanceof ApiClientError &&
        ['COURSE_RUN_UPDATE_CONFLICT', 'INVALID_COURSE_RUN_TRANSITION'].includes(cause.code)) {
        setStatusEditor(undefined); setNextStatus('');
        setError('교육 상태를 저장하지 못했습니다. 최신 목록을 확인해 주세요.');
        setRefresh((value) => value + 1);
      } else setSaveError(cause instanceof ApiClientError ? cause.message : '교육 상태를 변경하지 못했습니다.');
    }
    finally { setSaving(false); }
  }

  async function openSessions(row: CourseRun) {
    setSessions([]);
    setSessionLoadError('');
    setSessionRun(row); setSessionError(''); setEditingSession(undefined);
    if (canUpdateRun) sessionForm.resetFields();
    await loadSessions(row.id);
  }
  async function loadSessions(runId: string) {
    setSessionLoading(true);
    try {
      setSessions(await apiRequest<SessionRow[]>(`${endpoint}/${runId}/sessions`));
      setSessionLoadError('');
    } catch (cause) {
      setSessions([]);
      setSessionLoadError(cause instanceof ApiClientError ? cause.message : '회차 목록을 불러오지 못했습니다.');
    }
    finally { setSessionLoading(false); }
  }
  function editSession(row: SessionRow) {
    if (sessionSaving) return;
    setEditingSession(row);
    sessionForm.setFieldsValue({ startAt: seoulTime(row.startAt), endAt: seoulTime(row.endAt), title: row.title ?? '' });
  }
  async function saveSession(values: SessionValues) {
    if (!canUpdateRun || !sessionRun || sessionSaving || sessionLoading) return;
    setSessionSaving(true); setSessionError('');
    const body = { startAt: `${values.startAt.format('YYYY-MM-DDTHH:mm:ss')}+09:00`,
      endAt: `${values.endAt.format('YYYY-MM-DDTHH:mm:ss')}+09:00`, title: values.title?.trim() || null,
      ...(editingSession ? { version: editingSession.version } : {}) };
    try {
      const url = editingSession ? `${endpoint}/${sessionRun.id}/sessions/${editingSession.id}` : `${endpoint}/${sessionRun.id}/sessions`;
      await apiRequest<SessionRow>(url, { method: editingSession ? 'PUT' : 'POST', body: JSON.stringify(body) })
        .catch((cause: unknown) => {
          if (!editingSession || !(cause instanceof ApiClientError) || cause.code !== 'COURSE_SESSION_UPDATE_CONFLICT') throw cause;
          setSessionError('회차가 변경되었거나 삭제되었습니다. 최신 회차를 확인해 주세요.');
        });
      setEditingSession(undefined); sessionForm.resetFields(); await loadSessions(sessionRun.id);
    } catch (cause) { setSessionError(cause instanceof ApiClientError ? cause.message : '회차를 저장하지 못했습니다.'); }
    finally { setSessionSaving(false); }
  }
  async function deleteSession(row: SessionRow) {
    if (!canUpdateRun || !sessionRun || sessionSaving || sessionLoading) return;
    setSessionSaving(true);
    setSessionError('');
    try {
      await apiRequest<void>(`${endpoint}/${sessionRun.id}/sessions/${row.id}?version=${row.version}`, { method: 'DELETE' })
        .catch((cause: unknown) => {
          if (!(cause instanceof ApiClientError) || cause.code !== 'COURSE_SESSION_UPDATE_CONFLICT') throw cause;
          setSessionError('회차가 변경되었거나 삭제되었습니다. 최신 회차를 확인해 주세요.');
        });
      if (editingSession?.id === row.id) {
        setEditingSession(undefined);
        sessionForm.resetFields();
      }
      await loadSessions(sessionRun.id);
    } catch (cause) { setSessionError(cause instanceof ApiClientError ? cause.message : '회차를 삭제하지 못했습니다.'); }
    finally { setSessionSaving(false); }
  }

  async function openAssignments(row: CourseRun) {
    setAssignments([]); setAssignmentOptions(undefined);
    setAssignmentLoadError('');
    setAssignmentRun(row); setAssignmentError(''); setEditingAssignment(undefined); setAssignmentKey('');
    if (canUpdateRun) assignmentForm.resetFields();
    await loadAssignments(row.id);
  }
  async function loadAssignments(runId: string) {
    setAssignmentLoading(true);
    const [rows, available] = await Promise.allSettled([
      apiRequest<AssignmentRow[]>(`${endpoint}/${runId}/assignments`),
      canUpdateRun ? apiRequest<AssignmentOptions>(`${endpoint}/${runId}/assignments/options`) : undefined,
    ]);
    const errors: string[] = [];
    if (rows.status === 'fulfilled') setAssignments(rows.value);
    else {
      setAssignments([]);
      errors.push(rows.reason instanceof ApiClientError ? rows.reason.message : '강사 배정 내역을 불러오지 못했습니다.');
    }
    if (available.status === 'fulfilled') setAssignmentOptions(available.value);
    else {
      setAssignmentOptions(undefined);
      errors.push('강사와 회차 선택지를 불러오지 못했습니다.');
    }
    setAssignmentLoadError(errors.join(' '));
    setAssignmentLoading(false);
  }
  function editAssignment(row: AssignmentRow) {
    if (assignmentSaving) return;
    setEditingAssignment(row); setAssignmentKey('');
    assignmentForm.setFieldsValue({ instructorId: row.instructorId, sessionIds: row.sessionIds });
  }
  async function saveAssignment(values: AssignmentValues) {
    if (!canUpdateRun || !assignmentRun || !assignmentOptions || assignmentSaving || assignmentLoading) return;
    setAssignmentSaving(true); setAssignmentError('');
    try {
      if (editingAssignment) {
        await apiRequest<AssignmentRow>(`${endpoint}/${assignmentRun.id}/assignments/${editingAssignment.id}/sessions`, {
          method: 'PUT', body: JSON.stringify({ version: editingAssignment.version, sessionIds: values.sessionIds ?? [] }),
        }).catch((cause: unknown) => {
          if (!(cause instanceof ApiClientError) ||
            !['INSTRUCTOR_ASSIGNMENT_UPDATE_CONFLICT', 'INSTRUCTOR_ASSIGNMENT_NOT_FOUND'].includes(cause.code)) throw cause;
          setAssignmentError('강사 배정이 변경되었거나 삭제되었습니다. 최신 배정 내역을 확인해 주세요.');
        });
      } else {
        const key = assignmentKey || crypto.randomUUID(); setAssignmentKey(key);
        await apiRequest<AssignmentRow>(`${endpoint}/${assignmentRun.id}/assignments`, {
          method: 'POST', headers: { 'Idempotency-Key': key },
          body: JSON.stringify({ instructorId: values.instructorId, sessionIds: values.sessionIds ?? [] }),
        });
      }
      setEditingAssignment(undefined); setAssignmentKey(''); assignmentForm.resetFields(); await loadAssignments(assignmentRun.id);
    } catch (cause) { setAssignmentError(cause instanceof ApiClientError ? cause.message : '강사 배정을 저장하지 못했습니다.'); }
    finally { setAssignmentSaving(false); }
  }
  async function deleteAssignment(row: AssignmentRow) {
    if (!canUpdateRun || !assignmentRun || assignmentSaving || assignmentLoading) return;
    setAssignmentSaving(true);
    setAssignmentError('');
    try {
      await apiRequest<void>(`${endpoint}/${assignmentRun.id}/assignments/${row.id}?version=${row.version}`, { method: 'DELETE' })
        .catch((cause: unknown) => {
          if (!(cause instanceof ApiClientError) ||
            !['INSTRUCTOR_ASSIGNMENT_UPDATE_CONFLICT', 'INSTRUCTOR_ASSIGNMENT_NOT_FOUND'].includes(cause.code)) throw cause;
          setAssignmentError('강사 배정이 변경되었거나 삭제되었습니다. 최신 배정 내역을 확인해 주세요.');
        });
      if (editingAssignment?.id === row.id) {
        setEditingAssignment(undefined);
        setAssignmentKey('');
        assignmentForm.resetFields();
      }
      await loadAssignments(assignmentRun.id);
    } catch (cause) { setAssignmentError(cause instanceof ApiClientError ? cause.message : '강사 배정을 삭제하지 못했습니다.'); }
    finally { setAssignmentSaving(false); }
  }

  const columns: GridColumnMeta<CourseRun>[] = [
    { key: 'businessYear', title: '연도', align: 'center', width: 90, sortable: true },
    { key: 'seasonCode', title: '분기', align: 'center', width: 105, renderCell: (row) => options?.seasons.find((s) => s.businessYear === row.businessYear && s.seasonCode === row.seasonCode)?.name ?? row.seasonCode },
    { key: 'organizationName', title: '기관', align: 'left', width: 180, sortable: true },
    { key: 'courseName', title: '과정명', align: 'left', sortable: true, footerValue: () => `전체 ${result?.totalCount ?? 0}건` },
    { key: 'startDate', title: '교육기간', align: 'center', width: 210, sortable: true,
      renderCell: (row) => row.startDate && row.endDate ? `${row.startDate} ~ ${row.endDate}` : '미정' },
    { key: 'timeSlot', title: '시간대', align: 'center', width: 130, defaultVisible: false },
    { key: 'lectureHours', title: '강의시간', align: 'right', width: 105, defaultVisible: false },
    { key: 'headcount', title: '인원', align: 'right', width: 90, defaultVisible: false },
    ...(hasPermission('INSTRUCTOR', 'READ') ? [{
      key: 'instructorNames', title: '강사', align: 'left' as const, width: 180, defaultVisible: false,
    }] : []),
    { key: 'deliveryMode', title: '교육방식', align: 'center', width: 110, defaultVisible: false },
    { key: 'textbookNote', title: '교재', align: 'left', width: 180, defaultVisible: false },
    { key: 'status', title: '진행상태', align: 'center', width: 110, renderCell: (row) => <Tag>{statusLabels[row.status] ?? row.status}</Tag> },
    { key: 'ownerName', title: '운영담당', align: 'left', width: 120, defaultVisible: false },
    { key: 'reportStatus', title: '결과보고', align: 'center', width: 110, defaultVisible: false,
      renderCell: row => documentStatus(row.reportStatus) },
    { key: 'contractStatus', title: '계약서', align: 'center', width: 110, defaultVisible: false,
      renderCell: row => documentStatus(row.contractStatus) },
    { key: 'performanceCertificateStatus', title: '실적증명', align: 'center', width: 110, defaultVisible: false,
      renderCell: row => documentStatus(row.performanceCertificateStatus) },
  ];
  if (canCreate || canUpdateRun || canReadSchedule || canReadDeadlines || canReadEvidence) columns.push({
    key: 'actions', title: '관리', align: 'center', width: (canCreate ? 500 : 440) + (canReadEvidence ? 60 : 0) + (canSettle ? 85 : 0),
    renderCell: (row) => <>
      {canCreate && <Button size="small" disabled={loading} onClick={() => openCreate(row)}>복제</Button>}
      {canUpdateRun && <>
      <Button size="small" disabled={loading || row.status === 'CLOSED'} onClick={() => openEdit(row)}>수정</Button>
      {!['ENDED', 'CANCELLED', 'CLOSED'].includes(row.status) &&
        <Button size="small" disabled={loading} onClick={() => editStatus(row, false)}>상태변경</Button>}
      {canApprove && row.status === 'ENDED' && <Button size="small" disabled={loading || row.settlementStatus !== 'COMPLETE'}
        title="정산 완료 후 마감할 수 있습니다" onClick={() => editStatus(row, false)}>마감 승인</Button>}
      </>}
      {canSettle && !['CANCELLED', 'CLOSED'].includes(row.status) &&
        <Button size="small" disabled={loading} onClick={() => editStatus(row, true)}>정산 변경</Button>}
      {canReadSchedule && <>
      <Button size="small" onClick={() => void openSessions(row)}>회차</Button>
      <Button size="small" onClick={() => void openAssignments(row)}>강사</Button>
      </>}
      {canReadDeadlines && followUp && <Tag color={row.followUpStatus === 'COMPLETED' ? 'green' : 'gold'}>
        {followUp} 업무 · {row.followUpStatus ? followUpLabels[row.followUpStatus] ?? '미확인' : '기한 미등록'}
      </Tag>}
      {canReadDeadlines && <Button size="small" onClick={() => setDeadlineRun(row)}>계약 기한</Button>}
      {canReadDeadlines && <Button size="small" onClick={() => setChecklistRun(row)}>체크리스트</Button>}
      {canReadEvidence && <Button size="small" onClick={() => setEvidenceRun(row)}>증빙</Button>}
    </> });
  if (readBooks) {
    columns.push({ key: 'confirmedBookCost', title: '확정 교재비', align: 'right', width: 150, defaultVisible: false,
      allowOutput: hasPermission('BOOK_ORDER', 'DOWNLOAD'),
      renderCell: row => formatEducationWon(row.confirmedBookCost) });
  }
  if (readPayments) {
    columns.push({ key: 'paymentLedgerStatus', title: '지급 원장 상태', align: 'center', width: 140, defaultVisible: false,
      allowOutput: hasPermission('INSTRUCTOR_PAYMENT', 'DOWNLOAD'),
      renderCell: row => row.paymentLedgerStatus === 'SUBMITTED' ? '요청' : documentStatus(row.paymentLedgerStatus) });
  }
  if (canFinance) columns.push(
    { key: 'invoiceStatus', title: '계산서', align: 'center', width: 110, defaultVisible: false,
      renderCell: row => documentStatus(row.invoiceStatus) },
    { key: 'instructorPaymentStatus', title: '강사료 지급', align: 'center', width: 120, defaultVisible: false,
      renderCell: row => documentStatus(row.instructorPaymentStatus) },
    { key: 'settlementStatus', title: '정산 상태', align: 'center', width: 110, defaultVisible: false,
      renderCell: row => settlements[row.settlementStatus ?? 'UNKNOWN'] ?? '미확인' },
    { key: 'settlementDelayed', title: '정산 지연', align: 'center', width: 110,
      renderCell: (row) => row.settlementDelayed ? <Tag color="red">✓ 지연</Tag> : '—' },
    { key: 'revenue', title: '매출', align: 'right', width: 140, renderCell: (row) => row.revenue?.toLocaleString('ko-KR') ?? '—',
      footerValue: (totals) => formatEducationWon(totals.revenue) },
    { key: 'contractedInstructorFee', title: '계약 강사료', align: 'right', width: 150, renderCell: (row) => row.contractedInstructorFee?.toLocaleString('ko-KR') ?? '—',
      footerValue: (totals) => formatEducationWon(totals.contractedInstructorFee) },
    { key: 'plannedBookCost', title: '예정 교재비', align: 'right', width: 150, renderCell: (row) => row.plannedBookCost?.toLocaleString('ko-KR') ?? '—' },
  );

  const listYears = [...new Set([currentYear, ...(year == null ? [] : [year]), ...(options?.seasons.map((item) => item.businessYear) ?? [])])]
    .sort((left, right) => right - left);
  const listSeasons = new Map((options?.seasons ?? []).filter((item) => year == null || item.businessYear === year)
    .map((item) => [item.seasonCode, item.name]));
  const selectedSeason = educationSeasons.find(({ value }) => value === season);
  if (selectedSeason && !listSeasons.has(season)) listSeasons.set(season, selectedSeason.label);

  return <>
    {checklistRun && <Modal open title={`${checklistRun.courseName} · 체크리스트`} width={960}
      footer={null} onCancel={() => { setChecklistRun(undefined); if (followUp) setRefresh(value => value + 1); }}>
      <TaskChecklistPage runId={checklistRun.id} />
    </Modal>}
    {canReadEvidence && evidenceRun && <CourseEvidenceModal runId={evidenceRun.id} courseName={evidenceRun.courseName}
      canUpload={hasPermission('ATTACHMENT', 'CREATE')} canDownload={hasPermission('ATTACHMENT', 'DOWNLOAD')}
      onClose={() => setEvidenceRun(undefined)} />}
    {deadlineRun && <ContractDeadlineModal runId={deadlineRun.id} courseName={deadlineRun.courseName}
      canUpdate={hasPermission('TASK', 'UPDATE')} onClose={() => { setDeadlineRun(undefined); if (followUp) setRefresh(value => value + 1); }} />}
    {canReadDeadlines && followUp && <Alert type="info" showIcon
      message={`${followUp} 업무는 계약 기한에서 등록하고 체크리스트에서 처리 상태를 변경합니다. 실제 정산·지급 상태는 별도로 확인하세요.`} />}
    {error && <Alert type="error" showIcon message={error} />}
    {listError && <Alert type="error" showIcon message={listError}
      action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
    {!options && filterOptionsError && <Alert type="warning" showIcon message={filterOptionsError}
      action={<Button size="small" onClick={() => setFilterOptionsRefresh((value) => value + 1)}>연도·분기 다시 시도</Button>} />}
    <CommonDataGrid menuKey="course-runs" historyType={organizationId ? 'organization-history' : undefined}
      canDownload={hasPermission('COURSE_RUN', 'DOWNLOAD') && (!organizationId || hasPermission('ORGANIZATION_HISTORY', 'DOWNLOAD'))
        && (!selectedIssue || hasPermission(selectedIssue.source, 'DOWNLOAD'))}
      onExportCsv={onExportCsv}
      printFilters={[search && `검색어 ${search}`, year != null && `${year}년`, season !== 'all' && (listSeasons.get(season) ?? season),
        canFinance && settlementDelayedOnly && '정산 지연', selectedIssue?.label, mine && '내 담당 교육만']}
      columns={columns} rows={result?.rows ?? []} totalCount={result?.totalCount ?? 0}
      totals={result?.totals} missingCounts={result?.missingCounts}
      page={page} pageSize={pageSize} sort={sort} keyword={keyword} loading={loading} loadFailed={!!listError}
      onKeywordChange={setKeyword} onSearchSubmit={() => { setSearch(keyword.trim()); setPage(1); }} onPageChange={setPage}
      onPageSizeChange={(value) => { setPageSize(value); setPage(1); }} onSortChange={(value) => { setSort(value); setPage(1); }}
      filters={<>
        <Select aria-label="교육연도" value={year ?? 'all'} onChange={(value) => { setYear(value === 'all' ? undefined : Number(value)); setPage(1); }}
          options={[{ value: 'all', label: '전체 연도' }, ...listYears.map((item) => ({ value: item, label: `${item}년` }))]} />
        <Select aria-label="교육분기" value={season} onChange={(value) => { setSeason(value); setPage(1); }} options={[
          { value: 'all', label: '전체 분기' }, ...Array.from(listSeasons, ([value, label]) => ({ value, label })),
        ]} />
        {canFinance && <Select aria-label="정산·원장 점검" style={{ minWidth: 165 }}
          value={selectedIssue?.value ?? ''} onChange={value => { setIssue(value); setPage(1); }}
          options={[{ value: '', label: '전체 점검 항목' }, ...issueOptions]} />}
        <Checkbox checked={mine} onChange={event => { setMine(event.target.checked); setPage(1); }}>내 담당 교육만</Checkbox>
        {canFinance && <Checkbox checked={settlementDelayedOnly} onChange={(event) => {
          setSettlementDelayedOnly(event.target.checked);
          setPage(1);
        }}>정산 지연만</Checkbox>}
      </>}
      actions={canCreate && <Button type="primary" onClick={() => openCreate()}>교육 개설 등록</Button>} />
    <Modal title={editing ? '교육 개설 수정' : copySource ? '교육 개설 복제' : '교육 개설 등록'} open={open} forceRender okText={editing ? '저장' : '등록'} cancelText="취소" confirmLoading={saving || optionsLoading}
      okButtonProps={{ disabled: optionsLoading || Boolean(optionsError) }}
      onOk={() => form.submit()} onCancel={() => { if (!saving && !optionsLoading) setOpen(false); }}>
      {optionsError && <Alert type="error" showIcon message={optionsError}
        action={<Button size="small" onClick={() => void loadEditorOptions(!editing, copySource)}>다시 시도</Button>} />}
      {copySource && <Alert type="info" showIcon message="최신 표준 과정을 기준으로 개설합니다. 비어 있는 기관과 과정은 다시 선택해 주세요. 일정·강사 배정·금액·정산 내역은 복사되지 않습니다." />}
      {saveError && <Alert type="error" showIcon message={saveError} />}
      <Form form={form} layout="vertical" disabled={saving || optionsLoading || Boolean(optionsError)} onFinish={(values) => editing ? updateDetails(values) : create(values)}
        onValuesChange={() => { if (createKey) setCreateKey(''); }}>
        <Form.Item label="기관" name="organizationId" rules={[{ required: true }]}><Select showSearch optionFilterProp="label" options={(options?.organizations ?? []).map((o) => ({ value: o.id, label: o.name }))} /></Form.Item>
        {!editing && <Form.Item label="표준 과정" name="courseId" rules={[{ required: true }]}>
          <Select showSearch optionFilterProp="label" options={(options?.courses ?? []).map((c) => ({ value: c.id, label: `${c.name} (${c.code})` }))}
            onChange={(id: string) => { const selected = options?.courses.find((c) => c.id === id); form.setFieldsValue({ revisionId: selected?.revisionId, lectureHours: selected?.defaultHours ?? undefined }); }} />
        </Form.Item>}
        {!editing && <Form.Item name="revisionId" hidden rules={[{ required: true }]}><Input /></Form.Item>}
        <Form.Item label="연도" name="businessYear" rules={[{ required: true }]}><Select options={Array.from(new Set(options?.seasons.map((s) => s.businessYear) ?? [])).map((value) => ({ value, label: `${value}년` }))} onChange={() => form.setFieldsValue({ seasonCode: undefined })} /></Form.Item>
        <Form.Item label="분기" name="seasonCode" rules={[{ required: true }]}>
          <Select options={(options?.seasons ?? []).filter((s) => s.businessYear === selectedYear).map((s) => ({ value: s.seasonCode, label: s.name }))} />
        </Form.Item>
        <Form.Item label="교육기간" name="dates"><DatePicker.RangePicker style={{ width: '100%' }} /></Form.Item>
        <Form.Item label="일정 상태" name="scheduleStatus" rules={[{ required: true }]}><Select options={[
          { value: 'UNCONFIRMED', label: '미확정' }, { value: 'CONFIRMED', label: '확정' },
        ]} /></Form.Item>
        <Form.Item label="시간대" name="timeSlot"><Input maxLength={100} /></Form.Item>
        <Form.Item label="강의시간" name="lectureHours"><InputNumber min={0} max={999999.99} precision={2} style={{ width: '100%' }} /></Form.Item>
        <Form.Item label="인원" name="headcount"><InputNumber min={0} max={2147483647} precision={0} style={{ width: '100%' }} /></Form.Item>
      </Form>
    </Modal>
    <Modal title={`${settling ? '정산 변경' : closing ? '마감 승인' : '교육 상태 변경'} · ${statusEditor?.courseName ?? ''}`} open={statusEditor !== undefined}
      okText={closing ? '승인' : '변경'} cancelText="취소" confirmLoading={saving}
      okButtonProps={{ disabled: !nextStatus || (settling && nextStatus === statusEditor?.settlementStatus)
        || !!closeIssue || (closing && checked.length !== Object.keys(closeChecks).length) }}
      onOk={() => void updateStatus()} onCancel={() => { if (!saving) setStatusEditor(undefined); }}>
      {saveError && <Alert type="error" showIcon message={saveError} />}
      {settling ? <Select aria-label="정산 상태" style={{ width: '100%' }} value={nextStatus} onChange={setNextStatus}
        options={Object.entries(settlements).map(([value, label]) => ({ value, label }))} />
        : closing ? <>
          {closeIssue && <Alert type="error" showIcon message={closeIssue} />}
          {bookDifference && <Alert type="warning" showIcon message={`예정 교재비 ${statusEditor?.plannedBookCost?.toLocaleString('ko-KR')}원과 확정 교재비 ${formatEducationWon(statusEditor?.confirmedBookCost)}원이 다릅니다. 주문과 반품 내역을 확인하세요.`} />}
          {readPayments && statusEditor?.paymentLedgerStatus === 'PAID' &&
            ['DRAFT', 'PARTIAL', 'SUBMITTED', 'APPROVED', 'REVIEWED', 'REVIEW_REQUIRED'].includes(statusEditor.instructorPaymentStatus ?? '') &&
            <Alert type="warning" showIcon message="지급 원장은 지급 완료이지만 교육에 기록된 강사료 지급 상태가 다릅니다." />}
          <p>운영 기록과 청구·입금·지급 내역을 대조한 뒤 각 항목을 확인하세요. 승인 후 정산 변경이 제한됩니다.</p>
          <Checkbox.Group value={checked} onChange={setChecked}
            options={Object.entries(closeChecks).map(([value, label]) => ({ value, label: label + ' 확인' }))} />
        </> : <Select aria-label="변경할 교육 상태" style={{ width: '100%' }} value={nextStatus || undefined} onChange={setNextStatus} placeholder="변경할 상태를 선택하세요" options={[
        ...(statusEditor?.status === 'PROPOSED' ? [{ value: 'NEGOTIATING', label: '협의' }, { value: 'CANCELLED', label: '취소' }] : []),
        ...(statusEditor?.status === 'NEGOTIATING' ? [{ value: 'CONFIRMED', label: '확정' }, { value: 'CANCELLED', label: '취소' }] : []),
        ...(statusEditor?.status === 'CONFIRMED' ? [{ value: 'PREPARING', label: '준비' }, { value: 'CANCELLED', label: '취소' }] : []),
        ...(statusEditor?.status === 'PREPARING' ? [{ value: 'RUNNING', label: '진행' }, { value: 'CANCELLED', label: '취소' }] : []),
        ...(statusEditor?.status === 'RUNNING' ? [{ value: 'ENDED', label: '종료' }, { value: 'CANCELLED', label: '취소' }] : []),
      ]} />}
    </Modal>
    <Modal title={`회차 관리 · ${sessionRun?.courseName ?? ''}`} open={sessionRun !== undefined} width={760} forceRender
      footer={null} onCancel={() => { if (!sessionSaving && !sessionLoading) setSessionRun(undefined); }}>
      {sessionError && <Alert type="error" showIcon message={sessionError} />}
      {sessionRun && sessionLoadError && <Alert type="error" showIcon message={sessionLoadError}
        action={<Button size="small" loading={sessionLoading} disabled={sessionSaving}
          onClick={() => void loadSessions(sessionRun.id)}>다시 시도</Button>} />}
      {sessionLoading ? <Tag>불러오는 중</Tag> : sessions.map((row) => <div key={row.id} className="edu-panel" style={{ marginBottom: 8 }}>
        <Space wrap>
          <span>{seoulTime(row.startAt).format('YYYY.MM.DD HH:mm')} ~ {seoulTime(row.endAt).format('YYYY.MM.DD HH:mm')}</span>
          {row.title && <span>{row.title}</span>}
          {canUpdateRun && <Button size="small" disabled={sessionSaving} onClick={() => editSession(row)}>수정</Button>}
          {canUpdateRun && <Popconfirm title="이 회차를 삭제할까요?" disabled={sessionSaving} onConfirm={() => void deleteSession(row)}>
            <Button size="small" danger disabled={sessionSaving}>삭제</Button>
          </Popconfirm>}
        </Space>
      </div>)}
      {canUpdateRun && <>
        <Form form={sessionForm} layout="vertical" onFinish={saveSession} disabled={sessionSaving || sessionLoading}>
          <Form.Item label="회차 시작" name="startAt" rules={[{ required: true }]}><DatePicker showTime format="YYYY-MM-DD HH:mm" style={{ width: '100%' }} /></Form.Item>
          <Form.Item label="회차 종료" name="endAt" rules={[{ required: true }]}><DatePicker showTime format="YYYY-MM-DD HH:mm" style={{ width: '100%' }} /></Form.Item>
          <Form.Item label="회차명" name="title"><Input maxLength={200} /></Form.Item>
        </Form>
        <Space>
          <Button type="primary" loading={sessionSaving} disabled={sessionLoading} onClick={() => sessionForm.submit()}>{editingSession ? '회차 수정' : '회차 추가'}</Button>
          {editingSession && <Button disabled={sessionSaving} onClick={() => { setEditingSession(undefined); sessionForm.resetFields(); }}>수정 취소</Button>}
        </Space>
      </>}
    </Modal>
    <Modal title={`강사 배정 · ${assignmentRun?.courseName ?? ''}`} open={assignmentRun !== undefined} width={760} forceRender
      footer={null} onCancel={() => { if (!assignmentSaving && !assignmentLoading) setAssignmentRun(undefined); }}>
      {assignmentError && <Alert type="error" showIcon message={assignmentError} />}
      {assignmentRun && assignmentLoadError && <Alert type="error" showIcon message={assignmentLoadError}
        action={<Button size="small" loading={assignmentLoading} disabled={assignmentSaving}
          onClick={() => void loadAssignments(assignmentRun.id)}>다시 시도</Button>} />}
      {assignmentLoading ? <Tag>불러오는 중</Tag> : assignments.map((row) => <div key={row.id} className="edu-panel" style={{ marginBottom: 8 }}>
        <Space wrap>
          <strong>{row.instructorName}</strong><span>{row.primarySkill ?? ''}</span>
          <span>{row.sessionIds.length ? `${row.sessionIds.length}개 회차` : '교육 전체 배정'}</span>
          {row.feeUnit === 'UNKNOWN' && <Tag>강사료 미정</Tag>}
          {canUpdateRun && <Button size="small" disabled={assignmentSaving || !assignmentOptions} onClick={() => editAssignment(row)}>회차 수정</Button>}
          {canUpdateRun && <Popconfirm title="이 강사 배정을 삭제할까요?" disabled={assignmentSaving} onConfirm={() => void deleteAssignment(row)}>
            <Button size="small" danger disabled={assignmentSaving}>삭제</Button>
          </Popconfirm>}
        </Space>
      </div>)}
      {canUpdateRun && <Form form={assignmentForm} layout="vertical" disabled={assignmentSaving || assignmentLoading || !assignmentOptions} onFinish={saveAssignment}
        onValuesChange={() => { if (assignmentKey) setAssignmentKey(''); }}>
        {!editingAssignment && <Form.Item label="강사" name="instructorId" rules={[{ required: true }]}>
          <Select showSearch optionFilterProp="label" options={(assignmentOptions?.instructors ?? []).map((item) => ({
            value: item.id, label: item.primarySkill ? `${item.name} · ${item.primarySkill}` : item.name,
          }))} />
        </Form.Item>}
        <Form.Item label="담당 회차" name="sessionIds" extra="회차를 선택하지 않으면 교육 전체 담당으로 배정됩니다.">
          <Select mode="multiple" allowClear options={(assignmentOptions?.sessions ?? []).map((item) => ({
            value: item.id, label: `${seoulTime(item.startAt).format('MM.DD HH:mm')}–${seoulTime(item.endAt).format('HH:mm')}${item.title ? ` · ${item.title}` : ''}`,
          }))} />
        </Form.Item>
        <Space>
          <Button type="primary" loading={assignmentSaving} onClick={() => assignmentForm.submit()}>{editingAssignment ? '회차 저장' : '강사 배정'}</Button>
          {editingAssignment && <Button disabled={assignmentSaving} onClick={() => { setEditingAssignment(undefined); setAssignmentKey(''); assignmentForm.resetFields(); }}>새 강사</Button>}
        </Space>
      </Form>}
    </Modal>
  </>;
}
