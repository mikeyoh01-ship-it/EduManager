import { useEffect, useState } from 'react';
import { Alert, Button, Select, Tabs } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import type { ApiPageResponse } from '../../types/api';
import { CourseRunPage } from '../education/CourseRunPage';
import { BookOrderPage } from '../books/BookOrderPage';
import { PlatformContractPage } from '../platform/PlatformContractPage';
import { InstructorPaymentPage } from '../payment/InstructorPaymentPage';

interface Organization {
  id: string;
  name: string;
  active: boolean;
}

export function OrganizationHistoryPanel() {
  const { hasPermission } = useAuth();
  const canReadEducation = hasPermission('COURSE_RUN', 'READ');
  const canReadBooks = hasPermission('BOOK_ORDER', 'READ');
  const canReadPlatform = hasPermission('PLATFORM_CONTRACT', 'READ');
  const canReadPayments = hasPermission('INSTRUCTOR_PAYMENT', 'READ');
  const canRead = canReadEducation || canReadBooks || canReadPlatform || canReadPayments;
  const [selected, setSelected] = useState<{ value: string; label: string }>();
  const [search, setSearch] = useState('');
  const [options, setOptions] = useState<Organization[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [refresh, setRefresh] = useState(0);

  useEffect(() => {
    if (!canRead) return;
    const request = new AbortController();
    setLoading(true);
    setError('');
    setOptions([]);
    const timer = window.setTimeout(() => {
      const params = new URLSearchParams({ keyword: search.trim(), size: '20' });
      apiRequest<ApiPageResponse<Organization>>(`/api/organizations?${params}`, { signal: request.signal })
        .then(({ rows }) => { if (!request.signal.aborted) setOptions(rows); })
        .catch((cause: unknown) => {
          if (!request.signal.aborted) {
            setError(cause instanceof ApiClientError ? cause.message : '기관 목록을 불러오지 못했습니다.');
          }
        })
        .finally(() => { if (!request.signal.aborted) setLoading(false); });
    }, 250);
    return () => {
      window.clearTimeout(timer);
      request.abort();
    };
  }, [canRead, search, refresh]);

  if (!canRead) return <Alert type="info" showIcon message="조회할 수 있는 기관 이력이 없습니다." />;

  return <>
    {error && <Alert type="error" showIcon message={error}
      action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
    <Select aria-label="이력 조회 기관" placeholder="기관 이름을 입력하거나 선택하세요"
      allowClear showSearch labelInValue filterOption={false} loading={loading}
      value={selected} searchValue={search} onSearch={(value) => setSearch(value.slice(0, 200))}
      onChange={(value) => { setSelected(value); setSearch(''); }}
      options={options.map(({ id, name, active }) => ({ value: id, label: active ? name : `${name} (중지)` }))}
      notFoundContent={loading ? '기관을 불러오는 중입니다.' : error ? '조회 결과를 표시할 수 없습니다.' : '조회할 기관이 없습니다.'}
      style={{ width: 'min(100%, 360px)', marginBottom: 16 }} />
    {selected && <Tabs key={selected.value} items={[
      ...(canReadEducation ? [{ key: 'education', label: '교육', children: <CourseRunPage organizationId={selected.value} /> }] : []),
      ...(canReadBooks ? [{ key: 'books', label: '교재', children: <BookOrderPage organizationId={selected.value} /> }] : []),
      ...(canReadPlatform ? [{ key: 'platform', label: '플랫폼', children: <PlatformContractPage organizationId={selected.value} /> }] : []),
      ...(canReadPayments ? [{ key: 'payments', label: '강사료 지급', children: <InstructorPaymentPage organizationId={selected.value} /> }] : []),
    ]} />}
  </>;
}
