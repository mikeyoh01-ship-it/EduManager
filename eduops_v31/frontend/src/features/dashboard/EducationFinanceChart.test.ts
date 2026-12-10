import { init, setPlatformAPI } from 'echarts/core';
import { expect, it } from 'vitest';
import { educationFinanceChartOptions } from './EducationFinanceChart';

it('renders the comparison as SVG and uses exact amounts in the tooltip', () => {
  setPlatformAPI({ measureText: (text) => ({ width: text.length * 8 }) });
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
