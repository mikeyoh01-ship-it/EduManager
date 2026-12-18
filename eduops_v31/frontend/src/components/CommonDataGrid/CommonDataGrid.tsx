import React, { useEffect, useMemo, useState } from 'react';
import {
  flexRender,
  getCoreRowModel,
  useReactTable,
  type ColumnDef,
  type VisibilityState,
} from '@tanstack/react-table';
import { Button, Input, Select, Space, Tag, Typography } from 'antd';
import { DownloadOutlined, PrinterOutlined, SearchOutlined } from '@ant-design/icons';
import { apiRequest } from '../../api/client';
import type { UserListPreference } from '../../types/api';

export type GridAlign = 'left' | 'center' | 'right';

export interface GridColumnMeta<T> {
  key: string;
  title: string;
  align: GridAlign;
  width?: number;
  sortable?: boolean;
  defaultVisible?: boolean;
  allowOutput?: boolean;
  presetGroups?: string[];
  footerValue?: (totals: Record<string, unknown>) => React.ReactNode;
  renderCell?: (row: T) => React.ReactNode;
  accessor?: (row: T) => unknown;
}

export interface GridPreset {
  key: string;
  label: string;
  columns: string[];
}

export interface CommonDataGridProps<T extends { id?: string | number }> {
  menuKey: string;
  historyType?: string;
  columns: GridColumnMeta<T>[];
  presets?: GridPreset[];
  rows: T[];
  totalCount: number;
  totals?: Record<string, unknown>;
  missingCounts?: Record<string, number>;
  excludedCount?: number;
  page: number;
  pageSize: number;
  sort: string;
  keyword: string;
  loading?: boolean;
  loadFailed?: boolean;
  canDownload?: boolean;
  printFilters?: (string | false | null | undefined)[];
  selectedRowId?: string | number | null;
  filters?: React.ReactNode;
  actions?: React.ReactNode;
  onKeywordChange: (keyword: string) => void;
  onPageChange: (page: number) => void;
  onPageSizeChange: (size: number) => void;
  onSortChange: (sort: string) => void;
  onRowClick?: (row: T) => void;
  onExportCsv?: (visibleColumns: string[]) => void;
  onSearchSubmit?: () => void;
}

// Common grid menus use the actions key for screen-only management controls.
const isPrintable = (key: string) => key !== 'actions';
const cellClass = (key: string, align: GridAlign) =>
  `edu-align-${align}${isPrintable(key) ? '' : ' edu-no-print'}`;

const PAGE_SIZE_OPTIONS = [
  { value: 20, label: '20행' },
  { value: 30, label: '30행' },
  { value: 50, label: '50행' },
  { value: 100, label: '100행' },
  { value: 0, label: '전체 (상한 1,000행)' },
];

export function CommonDataGrid<T extends { id?: string | number }>({
  menuKey,
  historyType = '',
  columns,
  presets,
  rows,
  totalCount,
  totals = {},
  missingCounts = {},
  excludedCount = 0,
  page,
  pageSize,
  sort,
  keyword,
  loading = false,
  loadFailed = false,
  canDownload = false,
  printFilters = [],
  selectedRowId = null,
  filters,
  actions,
  onKeywordChange,
  onPageChange,
  onPageSizeChange,
  onSortChange,
  onRowClick,
  onExportCsv,
  onSearchSubmit,
}: CommonDataGridProps<T>) {
  const defaultVisibleKeys = useMemo(
    () => columns.filter((c) => c.defaultVisible !== false).map((c) => c.key),
    [columns],
  );

  const [columnVisibility, setColumnVisibility] = useState<VisibilityState>(() => {
    const state: VisibilityState = {};
    for (const col of columns) {
      state[col.key] = col.defaultVisible !== false;
    }
    return state;
  });

  const [prefLoaded, setPrefLoaded] = useState(false);

  useEffect(() => {
    let active = true;
    const query = historyType ? `?historyType=${encodeURIComponent(historyType)}` : '';
    apiRequest<UserListPreference>(`/api/preferences/${encodeURIComponent(menuKey)}${query}`)
      .then((pref) => {
        if (!active) return;
        const allowedKeys = new Set(columns.map((c) => c.key));
        const saved = (pref.visibleColumns || []).filter((k) => allowedKeys.has(k));
        if (saved.length > 0) {
          const nextVis: VisibilityState = {};
          for (const col of columns) {
            nextVis[col.key] = saved.includes(col.key);
          }
          setColumnVisibility(nextVis);
        }
        if (pref.pageSize !== pageSize && [0, 20, 30, 50, 100].includes(pref.pageSize)) {
          onPageSizeChange(pref.pageSize);
        }
        setPrefLoaded(true);
      })
      .catch(() => {
        if (active) setPrefLoaded(true);
      });
    return () => {
      active = false;
    };
  }, [menuKey, historyType]);

  const persistPreferences = (nextVisibility: VisibilityState, nextSize: number) => {
    if (!prefLoaded) return;
    const visibleKeys = columns.filter((c) => nextVisibility[c.key] !== false).map((c) => c.key);
    const query = historyType ? `?historyType=${encodeURIComponent(historyType)}` : '';
    apiRequest<UserListPreference>(`/api/preferences/${encodeURIComponent(menuKey)}${query}`, {
      method: 'PUT',
      body: JSON.stringify({ visibleColumns: visibleKeys, pageSize: nextSize }),
    }).catch(() => {
      // ignore background preference persistence failure
    });
  };

  const tanstackColumns = useMemo<ColumnDef<T>[]>(
    () =>
      columns.map((col) => ({
        id: col.key,
        header: col.title,
        accessorFn: (row) => (col.accessor ? col.accessor(row) : (row as Record<string, unknown>)[col.key]),
        cell: (ctx) => {
          if (col.renderCell) {
            return col.renderCell(ctx.row.original);
          }
          const val = ctx.getValue();
          if (val === null || val === undefined || val === '') {
            return <span className="edu-unconfirmed">미확인</span>;
          }
          return String(val);
        },
        meta: col,
      })),
    [columns],
  );

  const table = useReactTable({
    data: rows,
    columns: tanstackColumns,
    state: { columnVisibility },
    onColumnVisibilityChange: setColumnVisibility,
    getCoreRowModel: getCoreRowModel(),
    manualPagination: true,
    manualSorting: true,
  });

  const visibleColumns = table.getVisibleLeafColumns();
  const visibleKeys = visibleColumns.map((c) => c.id);
  const outputKeys = visibleKeys.filter(isPrintable);
  const printCount = outputKeys.length;
  const printWidth = columns.reduce((sum, column) =>
    sum + (outputKeys.includes(column.key) ? column.width ?? 0 : 0), 0);
  const printLayout = printCount >= 16 ? 'wide compact' : printCount >= 9 || printWidth > 1000 ? 'wide' : undefined;

  const handleToggleColumn = (key: string, checked: boolean) => {
    const next = { ...columnVisibility, [key]: checked };
    const remaining = columns.filter((c) => next[c.key] !== false).length;
    if (remaining === 0) {
      return;
    }
    setColumnVisibility(next);
    persistPreferences(next, pageSize);
  };

  const applyColumnSet = (targetKeys: string[]) => {
    const set = new Set(targetKeys);
    const next: VisibilityState = {};
    for (const col of columns) {
      next[col.key] = set.has(col.key);
    }
    setColumnVisibility(next);
    persistPreferences(next, pageSize);
  };

  const handleSortClick = (col: GridColumnMeta<T>) => {
    if (!col.sortable) return;
    const [currentField, currentDir] = sort.split(',');
    const nextDir = currentField === col.key && currentDir === 'asc' ? 'desc' : 'asc';
    onSortChange(`${col.key},${nextDir}`);
  };

  const changePageSize = (size: number) => {
    onPageSizeChange(size);
    onPageChange(1);
    persistPreferences(columnVisibility, size);
  };
  const partialResult = pageSize === 0 && !loading && !loadFailed && rows.length < totalCount;
  const resultCount = `검색 결과 ${totalCount.toLocaleString('ko-KR')}건`;
  const offset = (page - 1) * pageSize;
  const end = offset + rows.length;
  const showRange = pageSize > 0 && !loading && !loadFailed && rows.length > 0
    && rows.length < totalCount && end <= totalCount;
  const rangeStart = rows.length > 1 ? `${(offset + 1).toLocaleString('ko-KR')}~` : '';
  const resultSummary = showRange ? `${resultCount} 중 ${rangeStart}${end.toLocaleString('ko-KR')}번째` : resultCount;
  const effectiveSize = pageSize === 0 ? Math.max(totalCount, 1) : pageSize;
  const totalPages = pageSize === 0 ? 1 : Math.max(1, Math.ceil(totalCount / effectiveSize));
  const missingEntries = Object.entries(missingCounts).filter(([key, cnt]) => cnt > 0 && outputKeys.includes(key));
  const printNotes = [
    ...printFilters,
    ...missingEntries.map(([key, count]) =>
      `${columns.find(column => column.key === key)?.title} 미확인 ${count.toLocaleString('ko-KR')}건`),
    excludedCount > 0 && `합계 제외 ${excludedCount.toLocaleString('ko-KR')}건`,
    partialResult && Object.keys(totals).length > 0 && '합계는 검색 결과 전체 기준입니다.',
  ].filter(Boolean).join(' · ');
  const restrictedOutput = columns.filter(col => col.allowOutput === false && outputKeys.includes(col.key));
  const outputDisabled = loading || loadFailed || printCount === 0 || restrictedOutput.length > 0;

  return (
    <div className={!canDownload || outputDisabled ? 'edu-no-print' : undefined}>
      <div className="edu-grid-toolbar edu-no-print">
        {canDownload && restrictedOutput.length > 0 && <span role="status">
          {restrictedOutput.map(col => col.title).join(', ')} 열의 출력 권한이 없습니다. 해당 열을 해제하면 출력할 수 있습니다.
        </span>}
        <div className="edu-grid-toolbar-left">
          <Input
            allowClear
            prefix={<SearchOutlined />}
            placeholder="검색어 입력"
            value={keyword}
            onChange={(e) => onKeywordChange(e.target.value)}
            onPressEnter={() => onSearchSubmit?.()}
            style={{ width: 240 }}
          />
          {filters}
          {onSearchSubmit && (
            <Button onClick={onSearchSubmit}>조회</Button>
          )}
        </div>
        <div className="edu-grid-toolbar-right">
          {actions}
          {canDownload && onExportCsv && (
            <Button
              icon={<DownloadOutlined />}
              disabled={outputDisabled}
              onClick={() => onExportCsv(outputKeys)}
            >
              CSV 다운로드
            </Button>
          )}
          {canDownload && <Button icon={<PrinterOutlined />} disabled={outputDisabled}
            title={printCount === 0 ? '인쇄할 데이터 열을 선택하세요.' : undefined} onClick={() => window.print()}>
            인쇄
          </Button>}
        </div>
      </div>

      <details className="edu-coltools edu-no-print">
        <summary>
          표시 열 선택 ({visibleKeys.length} / {columns.length})
        </summary>
        <div className="edu-grid-toolbar" style={{ marginTop: 8, marginBottom: 6 }}>
          <Space wrap size="small">
            <Button size="small" onClick={() => applyColumnSet(defaultVisibleKeys)}>
              기본 열
            </Button>
            <Button size="small" onClick={() => applyColumnSet(columns.map((c) => c.key))}>
              전체 열
            </Button>
            {presets?.map((preset) => (
              <Button key={preset.key} size="small" onClick={() => applyColumnSet(preset.columns)}>
                {preset.label}
              </Button>
            ))}
          </Space>
        </div>
        <div className="edu-colchoices">
          {columns.map((col) => {
            const checked = columnVisibility[col.key] !== false;
            return (
              <label key={col.key}>
                <input
                  type="checkbox"
                  checked={checked}
                  onChange={(e) => handleToggleColumn(col.key, e.target.checked)}
                />
                <span>{col.title}</span>
              </label>
            );
          })}
        </div>
      </details>

      {partialResult && (
        <div className="edu-notice">
          <span>검색 결과 {totalCount.toLocaleString('ko-KR')}건 중 {rows.length.toLocaleString('ko-KR')}건만 표시합니다.</span>{' '}
          <span className="edu-no-print">
            <Button size="small" onClick={() => changePageSize(100)}>100행씩 보기</Button>
            {canDownload && onExportCsv && ' 전체 자료가 필요하면 CSV 다운로드를 이용하세요.'}
          </span>
        </div>
      )}

      <div className="edu-table-wrap">
        <table className="edu-table" data-print-layout={printLayout} aria-busy={loading}>
          {canDownload && !outputDisabled && printNotes && <caption className="edu-print-filters">{printNotes}</caption>}
          <colgroup>
            {visibleColumns.map((col) => {
              const meta = col.columnDef.meta as GridColumnMeta<T>;
              return (
                <col
                  key={col.id}
                  className={isPrintable(col.id) ? undefined : 'edu-no-print'}
                  style={meta.width ? { width: `${meta.width}px`, minWidth: `${meta.width}px` } : undefined}
                />
              );
            })}
          </colgroup>
          <thead>
            {showRange && printCount > 0 && (
              <tr className="edu-print-range">
                <td colSpan={printCount}>
                  {resultSummary} 행을 인쇄합니다.
                  {Object.keys(totals).length > 0 && ' 합계는 검색 결과 전체 기준입니다.'}
                </td>
              </tr>
            )}
            {table.getHeaderGroups().map((headerGroup) => (
              <tr key={headerGroup.id}>
                {headerGroup.headers.map((header) => {
                  const meta = header.column.columnDef.meta as GridColumnMeta<T>;
                  const [sortField, sortDir] = sort.split(',');
                  const isSorted = meta.sortable && sortField === meta.key;
                  const direction = sortDir === 'asc' ? 'ascending' : 'descending';
                  return (
                    <th key={header.id} className={cellClass(header.column.id, meta.align)} aria-sort={isSorted ? direction : undefined}>
                      {meta.sortable ? (
                        <>
                          <button
                            type="button"
                            className="edu-th-sort-btn edu-no-print"
                            onClick={() => handleSortClick(meta)}
                          >
                            <span>{meta.title}</span>
                            <span aria-hidden="true">
                              {isSorted ? (sortDir === 'asc' ? '▲' : '▼') : '↕'}
                            </span>
                          </button>
                          <span className="edu-print-heading" aria-hidden="true">
                            {meta.title}{isSorted && (sortDir === 'asc' ? ' ▲' : ' ▼')}
                          </span>
                        </>
                      ) : (
                        flexRender(header.column.columnDef.header, header.getContext())
                      )}
                    </th>
                  );
                })}
              </tr>
            ))}
          </thead>
          <tbody>
            {table.getRowModel().rows.length === 0 ? (
              <tr>
                <td colSpan={visibleColumns.length} className="edu-align-center" style={{ padding: '28px 14px' }}>
                  {!loading && !loadFailed && '검색 조건에 해당하는 데이터가 없습니다.'}
                </td>
              </tr>
            ) : (
              table.getRowModel().rows.map((row) => {
                const rowId = row.original.id;
                const isSelected = selectedRowId !== null && rowId === selectedRowId;
                return (
                  <tr
                    key={row.id}
                    className={isSelected ? 'selected-row' : undefined}
                    style={onRowClick ? { cursor: 'pointer' } : undefined}
                    onClick={() => onRowClick?.(row.original)}
                  >
                    {row.getVisibleCells().map((cell) => {
                      const meta = cell.column.columnDef.meta as GridColumnMeta<T>;
                      return (
                        <td key={cell.id} data-column={cell.column.id} className={cellClass(cell.column.id, meta.align)}>
                          {flexRender(cell.column.columnDef.cell, cell.getContext())}
                        </td>
                      );
                    })}
                  </tr>
                );
              })
            )}
          </tbody>
          {!loadFailed && <tfoot>
            <tr>
              {visibleColumns.map((col, idx) => {
                const meta = col.columnDef.meta as GridColumnMeta<T>;
                let content: React.ReactNode = '';
                if (meta.footerValue) {
                  content = meta.footerValue(totals);
                } else if (idx === 0) {
                  content = `합계 (${totalCount.toLocaleString('ko-KR')}건)`;
                }
                return (
                  <td key={col.id} className={cellClass(col.id, meta.align)}>
                    {content}
                  </td>
                );
              })}
            </tr>
          </tfoot>}
        </table>
      </div>

      <div className="edu-grid-foot edu-no-print">
        <Space wrap size="small">
          <Typography.Text strong role="status">
            {loading ? '조회 중입니다...' : loadFailed ? '검색 결과를 확인할 수 없습니다.' : resultSummary}
          </Typography.Text>
          {excludedCount > 0 && (
            <Tag color="orange">합계 제외 {excludedCount.toLocaleString('ko-KR')}건</Tag>
          )}
          {missingEntries.map(([field, count]) => (
            <Tag key={field}>미확인({field}): {count.toLocaleString('ko-KR')}건</Tag>
          ))}
        </Space>

        <Space wrap size="small">
          <Select
            aria-label="페이지당 행 수"
            value={pageSize}
            options={PAGE_SIZE_OPTIONS}
            style={{ width: 155 }}
            onChange={changePageSize}
          />
          <Button
            disabled={page <= 1}
            onClick={() => onPageChange(page - 1)}
          >
            이전
          </Button>
          <Typography.Text>
            {page} / {totalPages}
          </Typography.Text>
          <Button
            disabled={page >= totalPages}
            onClick={() => onPageChange(page + 1)}
          >
            다음
          </Button>
        </Space>
      </div>
    </div>
  );
}
