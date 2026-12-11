import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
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
