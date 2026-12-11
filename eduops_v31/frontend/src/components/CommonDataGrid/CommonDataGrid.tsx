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

  const effectiveSize = pageSize === 0 ? Math.max(totalCount, 1) : pageSize;
  const totalPages = pageSize === 0 ? 1 : Math.max(1, Math.ceil(totalCount / effectiveSize));
  const missingEntries = Object.entries(missingCounts).filter(([, cnt]) => cnt > 0);

  return (
    <div>
      <div className="edu-grid-toolbar edu-no-print">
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
              disabled={loading || loadFailed}
              onClick={() => onExportCsv(visibleKeys)}
            >
              CSV 다운로드
            </Button>
          )}
          <Button icon={<PrinterOutlined />} disabled={loading || loadFailed} onClick={() => window.print()}>
            인쇄
          </Button>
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

      {pageSize === 0 && totalCount > 1000 && (
        <div className="edu-notice edu-no-print">
          전체 조회 결과({totalCount.toLocaleString('ko-KR')}건)가 브라우저 표시 상한(1,000행)을 초과했습니다. 페이지 조회 또는 CSV 다운로드를 이용해 주세요.
        </div>
      )}

      <div className="edu-table-wrap">
        <table className="edu-table" aria-busy={loading}>
          <colgroup>
            {visibleColumns.map((col) => {
              const meta = col.columnDef.meta as GridColumnMeta<T>;
              return (
                <col
                  key={col.id}
                  style={meta.width ? { width: `${meta.width}px`, minWidth: `${meta.width}px` } : undefined}
                />
              );
            })}
          </colgroup>
          <thead>
            {table.getHeaderGroups().map((headerGroup) => (
              <tr key={headerGroup.id}>
                {headerGroup.headers.map((header) => {
                  const meta = header.column.columnDef.meta as GridColumnMeta<T>;
                  const [sortField, sortDir] = sort.split(',');
                  const isSorted = meta.sortable && sortField === meta.key;
                  const direction = sortDir === 'asc' ? 'ascending' : 'descending';
                  return (
                    <th key={header.id} className={`edu-align-${meta.align}`} aria-sort={isSorted ? direction : undefined}>
                      {meta.sortable ? (
                        <button
                          type="button"
                          className="edu-th-sort-btn"
                          onClick={() => handleSortClick(meta)}
                        >
                          <span>{flexRender(header.column.columnDef.header, header.getContext())}</span>
                          <span aria-hidden="true">
                            {isSorted ? (sortDir === 'asc' ? '▲' : '▼') : '↕'}
                          </span>
                        </button>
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
                        <td key={cell.id} className={`edu-align-${meta.align}`}>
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
                  <td key={col.id} className={`edu-align-${meta.align}`}>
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
            {loading ? '조회 중입니다...' : loadFailed ? '검색 결과를 확인할 수 없습니다.' : `검색 결과 ${totalCount.toLocaleString('ko-KR')}건`}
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
            onChange={(val) => {
              onPageSizeChange(val);
              onPageChange(1);
              persistPreferences(columnVisibility, val);
            }}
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
