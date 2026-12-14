import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { apiRequest } from '../../api/client';
import { CommonDataGrid, type GridColumnMeta } from './CommonDataGrid';

interface SampleRow {
  id: string;
  name: string;
  startDate: string;
  revenue: number | null;
}

vi.mock('../../api/client', () => ({
  apiRequest: vi.fn().mockResolvedValue({
    menuKey: 'course-runs',
    historyType: '',
    visibleColumns: ['name', 'startDate', 'revenue'],
    pageSize: 20,
  }),
}));

describe('CommonDataGrid', () => {
  const columns: GridColumnMeta<SampleRow>[] = [
    {
      key: 'name',
      title: '과정명',
      align: 'left',
      sortable: true,
      footerValue: () => '합계 (2건)',
    },
    {
      key: 'startDate',
      title: '시작일',
      align: 'center',
      sortable: true,
    },
    {
      key: 'revenue',
      title: '매출액',
      align: 'right',
      footerValue: (totals) => `${Number(totals.revenue ?? 0).toLocaleString('ko-KR')}원`,
    },
  ];

  const rows: SampleRow[] = [
    { id: '1', name: 'ADsP 과정', startDate: '2026-03-02', revenue: 5000000 },
    { id: '2', name: 'SQLD 과정', startDate: '2026-04-06', revenue: null },
  ];

  it('renders single table with colgroup, matching alignment across header/body/footer, and distinguishes null as 미확인', async () => {
    const onExportCsv = vi.fn();
    const { container } = render(
      <CommonDataGrid
        menuKey="course-runs"
        columns={columns}
        rows={rows}
        totalCount={2}
        totals={{ revenue: 5000000 }}
        missingCounts={{ revenue: 1 }}
        page={1}
        pageSize={20}
        sort="startDate,desc"
        keyword=""
        canDownload
        onKeywordChange={() => {}}
        onPageChange={() => {}}
        onPageSizeChange={() => {}}
        onSortChange={() => {}}
        onExportCsv={onExportCsv}
      />,
    );

    await waitFor(() => {
      expect(screen.getByText('ADsP 과정')).toBeInTheDocument();
    });

    const tables = container.querySelectorAll('table');
    expect(tables).toHaveLength(1);
    expect(container.querySelectorAll('table colgroup col')).toHaveLength(3);

    const ths = container.querySelectorAll('thead th');
    expect(ths[0]).toHaveClass('edu-align-left');
    expect(ths[1]).toHaveClass('edu-align-center');
    expect(ths[2]).toHaveClass('edu-align-right');
    expect(ths[0].querySelector('.edu-print-heading')).toHaveTextContent(/^과정명$/);
    expect(ths[1].querySelector('.edu-print-heading')).toHaveTextContent('시작일 ▼');
    expect(ths[1].querySelector('button')).toHaveClass('edu-no-print');
    expect(ths[2].querySelector('.edu-print-heading')).toBeNull();
    expect(screen.getByRole('columnheader', { name: '시작일' })).toHaveAttribute('aria-sort', 'descending');
    expect(screen.getByRole('columnheader', { name: '과정명' })).not.toHaveAttribute('aria-sort');
    expect(screen.getByRole('columnheader', { name: '매출액' })).not.toHaveAttribute('aria-sort');

    const tfootTds = container.querySelectorAll('tfoot td');
    expect(tfootTds[0]).toHaveClass('edu-align-left');
    expect(tfootTds[1]).toHaveClass('edu-align-center');
    expect(tfootTds[2]).toHaveClass('edu-align-right');
    expect(tfootTds[2]).toHaveTextContent('5,000,000원');

    expect(screen.getByText('미확인')).toBeInTheDocument();
    expect(screen.getByText('미확인(revenue): 1건')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /CSV 다운로드/ }));
    expect(onExportCsv).toHaveBeenCalledWith(['name', 'startDate', 'revenue']);
  });

  it('keeps management controls on screen but excludes the entire actions column from print', async () => {
    vi.mocked(apiRequest).mockResolvedValueOnce({ visibleColumns: ['name', 'actions'], pageSize: 20 });
    const actions: GridColumnMeta<SampleRow> = {
      key: 'actions', title: '관리', align: 'center', renderCell: () => <button>수정</button>,
    };
    const { container } = render(<CommonDataGrid
      menuKey="course-runs" canDownload columns={[...columns, actions]} rows={rows} totalCount={2}
      page={1} pageSize={20} sort="name,asc" keyword="" onKeywordChange={vi.fn()}
      onPageChange={vi.fn()} onPageSizeChange={vi.fn()} onSortChange={vi.fn()}
    />);
    await waitFor(() => expect(container.querySelectorAll('col')).toHaveLength(2));
    expect(screen.getAllByRole('button', { name: '수정' })).toHaveLength(2);
    for (const selector of ['colgroup col', 'thead th', 'tbody tr:first-child td', 'tfoot td']) {
      const cells = container.querySelectorAll(selector);
      expect(cells[0]).not.toHaveClass('edu-no-print');
      expect(cells[1]).toHaveClass('edu-no-print');
    }
    const print = screen.getByRole('button', { name: /인쇄/ });
    expect(print).toBeEnabled();
    fireEvent.click(screen.getByRole('checkbox', { name: '과정명' }));
    expect(print).toBeDisabled();
    fireEvent.click(screen.getByRole('checkbox', { name: '과정명' }));
    expect(print).toBeEnabled();
  });

  it.each([8, 9, 15, 16])('counts only the %i data columns when choosing the print layout', async (count) => {
    const keys = [...Array.from({ length: count }, (_, i) => 'data' + i), 'actions'];
    vi.mocked(apiRequest).mockResolvedValueOnce({ visibleColumns: keys, pageSize: 20 });
    render(<CommonDataGrid<SampleRow>
      menuKey="course-runs" columns={keys.map(key => ({ key, title: key, align: 'left' }))}
      rows={[]} totalCount={0} page={1} pageSize={20} sort="data0,asc" keyword=""
      onKeywordChange={vi.fn()} onPageChange={vi.fn()} onPageSizeChange={vi.fn()} onSortChange={vi.fn()}
    />);
    const table = await screen.findByRole('table');
    const layout = table.getAttribute('data-print-layout') ?? '';
    expect(layout.includes('wide')).toBe(count >= 9);
    expect(layout.includes('compact')).toBe(count >= 16);
  });

  it('requires download permission and prints applied filters and selected data columns only', async () => {
    const props = {
      menuKey: 'course-runs', columns, rows, totalCount: 2, page: 1, pageSize: 20,
      sort: 'startDate,desc', keyword: '입력 중', printFilters: ['검색어 적용값', '2026년', '동계'],
      missingCounts: { revenue: 1, restricted: 5 }, excludedCount: 2,
      onKeywordChange: vi.fn(), onPageChange: vi.fn(), onPageSizeChange: vi.fn(), onSortChange: vi.fn(),
    };
    const { container, rerender } = render(<CommonDataGrid {...props} />);
    expect(screen.queryByRole('button', { name: /인쇄/ })).toBeNull();
    expect(container.querySelector('table')?.closest('.edu-no-print')).not.toBeNull();
    rerender(<CommonDataGrid {...props} canDownload />);
    await waitFor(() => expect(container.querySelector('caption')).toHaveTextContent('검색어 적용값 · 2026년 · 동계'));
    expect(container.querySelector('caption')).toHaveTextContent('미확인 1건 · 합계 제외 2건');
    expect(container.querySelector('caption')).not.toHaveTextContent(/입력 중|5건/);
    rerender(<CommonDataGrid {...props} canDownload loadFailed />);
    expect(container.querySelector('caption')).toBeNull();
    expect(container.querySelector('table')?.closest('.edu-no-print')).not.toBeNull();
  });

  it('distinguishes the displayed range from full totals on paged printouts', async () => {
    const props = {
      menuKey: 'course-runs', columns, rows, totalCount: 1022, page: 52, pageSize: 20,
      sort: 'startDate,desc', keyword: '', totals: { revenue: 7000000 },
      onKeywordChange: vi.fn(), onPageChange: vi.fn(), onPageSizeChange: vi.fn(), onSortChange: vi.fn(),
    };
    const { container, rerender } = render(<CommonDataGrid {...props} />);
    const range = '검색 결과 1,022건 중 1,021~1,022번째';
    expect(await screen.findByRole('status')).toHaveTextContent(range);
    const printRange = () => container.querySelector('thead .edu-print-range td');
    expect(printRange()).toHaveTextContent(range);
    expect(printRange()).toHaveTextContent('합계는 검색 결과 전체 기준입니다.');
    expect(printRange()).toHaveAttribute('colspan', '3');
    expect(container.querySelector('tfoot')).toHaveTextContent('7,000,000원');
    rerender(<CommonDataGrid {...props} page={1} totals={{}} />);
    expect(printRange()).toHaveTextContent('검색 결과 1,022건 중 1~2번째');
    expect(printRange()).not.toHaveTextContent('합계는');
    rerender(<CommonDataGrid {...props} rows={rows.slice(0, 1)} totalCount={1021} />);
    expect(printRange()).toHaveTextContent('검색 결과 1,021건 중 1,021번째');
    for (const overrides of [{ loading: true }, { loadFailed: true }, { rows: [] },
      { page: 1, totalCount: 2 }, { pageSize: 0 }]) {
      rerender(<CommonDataGrid {...props} {...overrides} />);
      expect(printRange()).toBeNull();
      expect(screen.getByRole('status')).not.toHaveTextContent('번째');
    }
  });

  it('marks partial all-row results for print and offers paging with only available download options', async () => {
    const props = {
      menuKey: 'course-runs', columns, rows, totalCount: 1001, page: 1, pageSize: 0, sort: 'startDate,desc', keyword: '',
      onKeywordChange: vi.fn(), onPageChange: vi.fn(), onPageSizeChange: vi.fn(), onSortChange: vi.fn(),
    };
    const { rerender } = render(<CommonDataGrid {...props} canDownload />);
    await waitFor(() => expect(props.onPageSizeChange).toHaveBeenCalledWith(20));
    props.onPageSizeChange.mockClear();
    const notice = screen.getByText(/검색 결과 1,001건 중 2건만 표시/);
    expect(notice.closest('.edu-no-print')).toBeNull();
    expect(screen.queryByText(/CSV 다운로드/)).toBeNull();
    const paginate = screen.getByRole('button', { name: '100행씩 보기' });
    expect(paginate.closest('.edu-no-print')).not.toBeNull();
    fireEvent.click(paginate);
    expect(props.onPageSizeChange).toHaveBeenCalledWith(100);
    expect(props.onPageChange).toHaveBeenCalledWith(1);
    expect(apiRequest).toHaveBeenLastCalledWith('/api/preferences/course-runs', {
      method: 'PUT', body: JSON.stringify({ visibleColumns: ['name', 'startDate', 'revenue'], pageSize: 100 }),
    });

    rerender(<CommonDataGrid {...props} canDownload />);
    expect(screen.queryByText(/CSV 다운로드/)).toBeNull();
    rerender(<CommonDataGrid {...props} onExportCsv={vi.fn()} />);
    expect(screen.queryByText(/CSV 다운로드/)).toBeNull();
    rerender(<CommonDataGrid {...props} canDownload onExportCsv={vi.fn()} />);
    expect(screen.getByText(/CSV 다운로드를 이용/)).toBeVisible();
    for (const overrides of [{ loading: true }, { loadFailed: true }, { pageSize: 100 }, { totalCount: 2 }]) {
      rerender(<CommonDataGrid {...props} {...overrides} />);
      expect(screen.queryByText(/건만 표시/)).toBeNull();
      expect(screen.queryByRole('button', { name: '100행씩 보기' })).toBeNull();
    }
  });

  it('announces loading and then the latest result count while keeping the table available', () => {
    const props = {
      menuKey: 'course-runs', columns, rows, totalCount: 2, page: 1, pageSize: 20, sort: 'startDate,desc', keyword: '',
      onKeywordChange: vi.fn(), onPageChange: vi.fn(), onPageSizeChange: vi.fn(), onSortChange: vi.fn(),
      canDownload: true, onExportCsv: vi.fn(),
    };
    const { rerender } = render(<CommonDataGrid {...props} />);
    const status = screen.getByRole('status');
    expect(status).toHaveTextContent('검색 결과 2건');

    rerender(<CommonDataGrid {...props} loading />);
    expect(screen.getByRole('status')).toBe(status);
    expect(status).toHaveTextContent('조회 중입니다...');
    expect(screen.getByRole('table')).toHaveAttribute('aria-busy', 'true');
    expect(screen.getByText('ADsP 과정')).toBeVisible();
    const csv = screen.getByRole('button', { name: /CSV 다운로드/ });
    const print = screen.getByRole('button', { name: /인쇄/ });
    expect(csv).toBeDisabled();
    expect(print).toBeDisabled();
    fireEvent.click(csv);
    expect(props.onExportCsv).not.toHaveBeenCalled();

    rerender(<CommonDataGrid {...props} rows={[]} totalCount={0} loadFailed />);
    expect(status).toHaveTextContent('검색 결과를 확인할 수 없습니다.');
    expect(screen.queryByText('검색 조건에 해당하는 데이터가 없습니다.')).toBeNull();
    expect(screen.queryByText('합계 (0건)')).toBeNull();
    expect(csv).toBeDisabled();
    expect(print).toBeDisabled();

    rerender(<CommonDataGrid {...props} rows={[]} totalCount={0} />);
    expect(status).toHaveTextContent('검색 결과 0건');
    expect(screen.getByText('검색 조건에 해당하는 데이터가 없습니다.')).toBeVisible();

    rerender(<CommonDataGrid {...props} rows={rows.slice(0, 1)} totalCount={1} />);
    expect(status).toHaveTextContent('검색 결과 1건');
    expect(screen.getByRole('table')).toHaveAttribute('aria-busy', 'false');
    expect(csv).toBeEnabled();
    expect(print).toBeEnabled();
    fireEvent.click(csv);
    expect(props.onExportCsv).toHaveBeenCalledOnce();
  });
});
