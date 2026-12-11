import { useEffect, useRef } from 'react';
import { init, use, type ComposeOption } from 'echarts/core';
import { BarChart, type BarSeriesOption } from 'echarts/charts';
import { GridSimpleComponent, LegendPlainComponent, TooltipComponent,
  type GridComponentOption, type LegendComponentOption, type TooltipComponentOption } from 'echarts/components';
import { LegacyGridContainLabel } from 'echarts/features';
import { SVGRenderer } from 'echarts/renderers';
import { formatEducationWon } from '../education/educationAmounts';

use([BarChart, GridSimpleComponent, LegendPlainComponent, TooltipComponent, LegacyGridContainLabel, SVGRenderer]);

interface SeriesRow {
  label: string;
  revenue: string | null;
  contractedInstructorFee: string | null;
}

const metrics = [
  { key: 'revenue', name: '교육 매출' },
  { key: 'contractedInstructorFee', name: '세전 계약 강사료' },
] as const;

type ChartOption = ComposeOption<BarSeriesOption | GridComponentOption | LegendComponentOption | TooltipComponentOption>;

export function educationFinanceChartOptions(rows: SeriesRow[]): ChartOption {
  return {
    color: ['#855534', '#345f66'],
    legend: { top: 0 },
    grid: { left: 16, right: 16, top: 62, bottom: 16, containLabel: true },
    xAxis: { type: 'category', data: rows.map(({ label }) => label), axisLabel: { interval: 0 } },
    yAxis: { type: 'value', name: '만원' },
    tooltip: {
      trigger: 'axis',
      renderMode: 'richText',
      formatter: (points) => {
        const first = Array.isArray(points) ? points[0] : points;
        const row = first && rows[first.dataIndex];
        if (!row) return '';
        return [row.label, ...metrics.map(({ key, name }) =>
          `${name}: ${row[key] === null ? '미확인' : `${formatEducationWon(row[key])}원`}`)].join('\n');
      },
    },
    series: metrics.map(({ key, name }) => ({
      name, type: 'bar', data: rows.map((row) => row[key] === null ? '-' : Number(row[key]) / 10000),
    })),
  };
}

export default function EducationFinanceChart({ rows }: { rows: SeriesRow[] }) {
  const container = useRef<HTMLDivElement>(null);
  const chartRef = useRef<ReturnType<typeof init> | null>(null);

  useEffect(() => {
    const element = container.current;
    if (!element) return;
    const chart = init(element, undefined, { renderer: 'svg' });
    chartRef.current = chart;
    const observer = new ResizeObserver(() => chart.resize());
    observer.observe(element);
    return () => {
      observer.disconnect();
      chart.dispose();
      chartRef.current = null;
    };
  }, []);

  useEffect(() => {
    chartRef.current?.setOption(educationFinanceChartOptions(rows));
  }, [rows]);

  return <div ref={container} style={{ width: '100%', height: 290 }} role="img"
    aria-label="교육 매출과 세전 계약 강사료 비교. 정확한 원 단위 금액은 아래 표에 표시합니다." />;
}
