import { render, screen } from '@testing-library/react';
import { getInstanceByDom, init, setPlatformAPI } from 'echarts/core';
import { createElement } from 'react';
import { beforeEach, expect, it, vi } from 'vitest';
import EducationFinanceChart, { educationFinanceChartOptions } from './EducationFinanceChart';

beforeEach(() => setPlatformAPI({ measureText: (text) => ({ width: text.length * 8 }) }));

it('renders the comparison as SVG and uses exact amounts in the tooltip', () => {
  const options = educationFinanceChartOptions([
    { label: '2025년', revenue: '999999999999999999', contractedInstructorFee: null },
    { label: '2026년', revenue: '1200000', contractedInstructorFee: '0' },
  ]);
  const chart = init(null, undefined, { renderer: 'svg', ssr: true, width: 780, height: 290 });
  try {
    chart.setOption(options);
    const svg = chart.renderToSVGString();
    expect(svg).toContain('<svg');
    expect(svg).toContain('2025년');
    expect(svg).toContain('2026년');
    expect(svg).toContain('교육 매출');
    expect(svg).toContain('세전 계약 강사료');
    const tooltip = options.tooltip;
    const formatter = !Array.isArray(tooltip) && tooltip?.formatter;
    if (typeof formatter !== 'function') throw new Error('Missing chart tooltip formatter');
    const renderTooltip = (dataIndex: number) =>
      formatter([{ dataIndex }] as Parameters<typeof formatter>[0], '', () => undefined);
    expect(renderTooltip(0)).toContain('999,999,999,999,999,999원');
    expect(renderTooltip(0)).toContain('미확인');
    expect(renderTooltip(1)).toContain('세전 계약 강사료: 0원');
  } finally {
    chart.dispose();
  }
});

it('updates the existing chart when rows change and disposes it on unmount', () => {
  const width = vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockReturnValue(780);
  const height = vi.spyOn(HTMLElement.prototype, 'clientHeight', 'get').mockReturnValue(290);
  try {
    const { rerender, unmount } = render(createElement(EducationFinanceChart, {
      rows: [{ label: '2025년', revenue: '10000', contractedInstructorFee: null }],
    }));
    const element = screen.getByRole('img');
    const chart = getInstanceByDom(element);
    if (!chart) throw new Error('Missing chart instance');

    rerender(createElement(EducationFinanceChart, {
      rows: [{ label: '2026년', revenue: '30000', contractedInstructorFee: '10000' }],
    }));

    expect(getInstanceByDom(element)).toBe(chart);
    expect(chart.getOption()).toMatchObject({
      xAxis: [{ data: ['2026년'] }],
      series: [{ data: [3] }, { data: [1] }],
    });
    unmount();
    expect(chart.isDisposed()).toBe(true);
  } finally {
    width.mockRestore();
    height.mockRestore();
  }
});
