import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, DatePicker, Select, Tag } from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import utc from 'dayjs/plugin/utc';
import timezone from 'dayjs/plugin/timezone';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CommonDataGrid, type GridColumnMeta } from '../../components/CommonDataGrid/CommonDataGrid';
import type { ApiPageResponse, AuditEventRecord } from '../../types/api';

dayjs.extend(utc);
dayjs.extend(timezone);

export const AuditLogPage: React.FC = () => {
  const { hasPermission } = useAuth();
  const [rows, setRows] = useState<AuditEventRecord[]>([]);
  const [totalCount, setTotalCount] = useState(0);
  const [loading, setLoading] = useState(true);
  const [listError, setListError] = useState('');
  const [refresh, setRefresh] = useState(0);

  const [keyword, setKeyword] = useState('');
  const [outcomeFilter, setOutcomeFilter] = useState('');
  const [dateRange, setDateRange] = useState<[Dayjs | null, Dayjs | null] | null>(null);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [sort, setSort] = useState('occurredAt,desc');
  const [selectedId, setSelectedId] = useState<number | null>(null);

  const canDownload = hasPermission('AUDIT', 'DOWNLOAD');

  const fetchAudit = useCallback(async (signal: AbortSignal) => {
    setLoading(true);
    setListError('');
    setRows([]);
    setTotalCount(0);
    try {
      const params = new URLSearchParams({
        page: String(page),
        size: String(pageSize),
        sort,
      });
      if (keyword.trim()) params.set('keyword', keyword.trim());
      if (outcomeFilter) params.set('outcome', outcomeFilter);
      if (dateRange?.[0]) params.set('from', dateRange[0].format('YYYY-MM-DD'));
      if (dateRange?.[1]) params.set('to', dateRange[1].format('YYYY-MM-DD'));

      const res = await apiRequest<ApiPageResponse<AuditEventRecord>>(`/api/admin/audit?${params.toString()}`, { signal });
      if (signal.aborted) return;
      setRows(res.rows);
      setTotalCount(res.totalCount);
    } catch (err) {
      if (!signal.aborted) setListError(err instanceof ApiClientError ? err.message : '감사 이력 조회에 실패했습니다.');
    } finally {
      if (!signal.aborted) setLoading(false);
    }
  }, [page, pageSize, sort, keyword, outcomeFilter, dateRange]);

  useEffect(() => {
    const request = new AbortController();
    void fetchAudit(request.signal);
    return () => request.abort();
  }, [fetchAudit, refresh]);

  const columns = useMemo<GridColumnMeta<AuditEventRecord>[]>(
    () => [
      {
        key: 'occurredAt',
        title: '발생시각',
        align: 'center',
        width: 170,
        sortable: true,
        renderCell: (row) => dayjs(row.occurredAt).tz('Asia/Seoul').format('YYYY-MM-DD HH:mm:ss'),
        footerValue: () => `합계 (${totalCount.toLocaleString('ko-KR')}건)`,
      },
      {
        key: 'actorLoginId',
        title: '수행자',
        align: 'left',
        width: 130,
        sortable: true,
      },
      {
        key: 'action',
        title: '행위',
        align: 'center',
        width: 180,
        sortable: true,
      },
      {
        key: 'outcome',
        title: '결과',
        align: 'center',
        width: 100,
        sortable: true,
        renderCell: (row) => {
          const color = row.outcome === 'SUCCESS' ? 'green' : row.outcome === 'DENIED' ? 'red' : 'orange';
          return <Tag color={color}>{row.outcome}</Tag>;
        },
      },
      {
        key: 'targetType',
        title: '대상유형',
        align: 'center',
        width: 120,
      },
      {
        key: 'targetId',
        title: '대상ID',
        align: 'left',
        width: 240,
      },
      {
        key: 'requestId',
        title: '요청ID',
        align: 'center',
        width: 240,
      },
      {
        key: 'safeDetails',
        title: '안전 상세정보',
        align: 'left',
        width: 260,
        defaultVisible: false,
      },
    ],
    [totalCount],
  );

  const handleExportCsv = (visibleColumns: string[]) => {
    const params = new URLSearchParams({ sort });
    if (keyword.trim()) params.set('keyword', keyword.trim());
    if (outcomeFilter) params.set('outcome', outcomeFilter);
    if (dateRange?.[0]) params.set('from', dateRange[0].format('YYYY-MM-DD'));
    if (dateRange?.[1]) params.set('to', dateRange[1].format('YYYY-MM-DD'));
    for (const col of visibleColumns) {
      params.append('columns', col);
    }
    window.location.assign(`/api/admin/audit/export?${params.toString()}`);
  };

  return (
    <div className="edu-panel">
      <div className="edu-notice">
        감사 이력은 불변 기록이며 비밀번호·토큰·개인정보 원문은 기록하지 않습니다.
      </div>
      {listError && <Alert type="error" showIcon message={listError}
        action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
      <CommonDataGrid
        printFilters={[keyword.trim() && `검색어 ${keyword.trim()}`, outcomeFilter, dateRange?.[0] && `${dateRange[0].format('YYYY-MM-DD')}부터`, dateRange?.[1] && `${dateRange[1].format('YYYY-MM-DD')}까지`]}
        menuKey="admin-audit"
        columns={columns}
        rows={rows}
        totalCount={totalCount}
        page={page}
        pageSize={pageSize}
        sort={sort}
        keyword={keyword}
        loading={loading}
        loadFailed={!!listError}
        canDownload={canDownload}
        selectedRowId={selectedId}
        onKeywordChange={setKeyword}
        onPageChange={setPage}
        onPageSizeChange={setPageSize}
        onSortChange={setSort}
        onRowClick={(r) => setSelectedId(r.id)}
        onExportCsv={handleExportCsv}
        onSearchSubmit={() => {
          setPage(1);
          setRefresh((value) => value + 1);
        }}
        filters={
          <>
            <Select
              aria-label="결과 필터"
              allowClear
              placeholder="전체 결과"
              value={outcomeFilter || undefined}
              style={{ width: 130 }}
              options={[
                { value: 'SUCCESS', label: 'SUCCESS' },
                { value: 'FAILURE', label: 'FAILURE' },
                { value: 'DENIED', label: 'DENIED' },
              ]}
              onChange={(v) => {
                setOutcomeFilter(v || '');
                setPage(1);
              }}
            />
            <DatePicker.RangePicker
              value={dateRange}
              onChange={(vals) => {
                setDateRange(vals);
                setPage(1);
              }}
            />
          </>
        }
      />
    </div>
  );
};
