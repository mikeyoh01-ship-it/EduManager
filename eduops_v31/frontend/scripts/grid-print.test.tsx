import { mkdirSync, writeFileSync, readFileSync } from 'node:fs';
import { fireEvent, render, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import { BookOrderPage } from '../src/features/books/BookOrderPage';
import { CourseRunPage } from '../src/features/education/CourseRunPage';
import { InstructorPaymentPage } from '../src/features/payment/InstructorPaymentPage';
import { PlatformContractPage } from '../src/features/platform/PlatformContractPage';
import { CourseMasterPage } from '../src/features/course/CourseMasterPage';
import { InstructorPage } from '../src/features/instructor/InstructorPage';
import { OrganizationMasterPanel } from '../src/features/organization/OrganizationMasterPanel';
import { TaskChecklistPage } from '../src/features/task/TaskChecklistPage';
import { AuditLogPage } from '../src/features/admin/AuditLogPage';

vi.mock('../src/app/AuthContext', () => ({
  useAuth: () => ({ hasPermission: (_: string, action: string) => ['READ', 'READ_FINANCE', 'DOWNLOAD', 'UPDATE'].includes(action) }),
}));

const rows = Array.from({ length: 20 }, (_, i) => {
  const code = 'R' + String(i + 1).padStart(2, '0');
  return {
    id: code, name: code + ' 가상 교육센터', code, category: '교육', defaultHours: 10, revisionNo: 3,
    businessYear: 2026, seasonCode: 'WINTER', organizationName: code + ' 가상 교육센터',
    courseName: '업무 데이터 분석과 실습', startDate: '2026-01-03', endDate: '2026-02-28',
    revenue: 12345678, revenueExact: '12345678', contractedInstructorFee: 1000000, plannedBookCost: 500000,
    settlementDelayed: i === 1, settlementStatus: 'BILLED', status: 'CONFIRMED', active: true,
    confirmedBookCost: '456789', paymentLedgerStatus: 'PARTIAL',
    instructorNames: '가상강사 A, 가상강사 B', ownerName: '가상 운영자', invoiceStatus: 'ISSUED',
    instructorPaymentStatus: 'PAID', reportStatus: 'SUBMITTED', contractStatus: 'SIGNED',
    performanceCertificateStatus: 'COMPLETE',
    serviceName: '교육 플랫폼', renewalLeadDays: 30, bookTitle: '교재 실습편', quantity: 24,
    unitPrice: 12345, amount: 296280, orderDate: '2026-01-02', supplierName: '가상 공급처',
    shippedDate: '2026-01-04', note: i === 0 ? 'ABCDEFGHIJKLMNOPQRSTUVWXYZ01234567890123456789' : '대조 완료',
    primarySkill: '기초 통계', skills: ['실습', '자료 분석'], region: '서울', education: '석사', school: '가상대학교',
    taskType: 'RESULT_REPORT', source: 'EDUCATION', organization: code + ' 교육센터', subject: '통계 교육',
    dueDate: '2026-02-28', overdue: i === 0, owner: '가상 담당자',
    action: 'INSTRUCTOR_PAYMENT_TAX_REVIEW_ATTACH', actorLoginId: 'test.operator', outcome: 'SUCCESS',
    occurredAt: '2026-02-01T12:00:00+09:00', targetType: 'INSTRUCTOR_PAYMENT', targetId: code,
    requestId: '12345678-abcd-4321-9876-012345678900',
    paymentKind: '강사료', purpose: '출강', payeeName: '가상 강사', originalPeriod: '2026-01-03 ~ 2026-02-28',
    taxMode: 'PERSON_33', baseFee: '1000000', materialFee: '20000', otherAmount: '3000',
    reimbursedAmount: '50000', withholdingBase: '1023000', vatAmount: '0', withholdingTax: '33759',
    netExpected: '1039241', sourceNet: i === 0 ? '12345678901234.1234' : '1039241',
    actualPaid: '1039241', batchNo: 3, paidDate: '2026-03-01',
  };
});

vi.mock('../src/api/client', async original => ({
  ...await original<typeof import('../src/api/client')>(),
  apiRequest: async (url: string) => {
    if (url.startsWith('/api/preferences/')) return { visibleColumns: [], pageSize: 20 };
    const payment = url.startsWith('/api/instructor-payments');
    const tasks = url.startsWith('/api/tasks');
    return {
      seasons: [], courses: [], organizations: [], totalCount: 120,
      rows: rows.map(row => ({ ...row, status: payment ? 'PAID' : tasks ? 'PLANNED' : row.status })),
      totals: { revenue: '1481481360', contractedInstructorFee: '120000000', netBookCost: '35553600',
        baseFee: '120000000', actualPaid: '124708920', sourceNet: '12345678901234.1234' },
      missingCounts: { baseFee: 1, revenue: 2 },
    };
  },
}));

it.each([
  ['education', CourseRunPage], ['books', BookOrderPage], ['instructors', InstructorPage],
  ['platform', PlatformContractPage], ['payments', InstructorPaymentPage], ['tasks', TaskChecklistPage],
  ['organizations', OrganizationMasterPanel], ['courses', CourseMasterPage], ['audit', AuditLogPage],
] as const)('renders the printable rows for %s', async (name, Page) => {
  const { container } = render(<MemoryRouter><div className="edu-shell">
    <aside className="edu-sidebar">메뉴</aside><main className="edu-main"><div className="edu-panel">
      <Page />
    </div></main></div></MemoryRouter>);
  await waitFor(() => expect(container.querySelectorAll('.edu-table tbody tr')).toHaveLength(20), { timeout: 10000 });
  const table = container.querySelector('.edu-table')!;
  if (name === 'education') {
    fireEvent.click(container.querySelector('.edu-coltools summary')!);
    fireEvent.click([...container.querySelectorAll('.edu-coltools button')].find(b => b.textContent === '전체 열')!);
    expect(table).toHaveAttribute('data-print-layout', 'wide compact');
    const row = table.querySelector('tbody tr')!;
    for (const value of ['가상강사 A, 가상강사 B', '가상 운영자', '발행', '지급 완료', '제출', '서명 완료', '완료', '456,789', '부분 지급']) {
      expect(row).toHaveTextContent(value);
    }
  }
  expect(table.closest('.edu-no-print')).toBeNull();
  if (name === 'audit') expect(table).toHaveAttribute('data-print-layout', 'wide');
  if (name === 'payments') expect(table).toHaveAttribute('data-print-layout', 'wide compact');
  expect(table.querySelector('.edu-print-range')).toHaveTextContent('120건 중 1~20번째');
  expect(table.querySelectorAll('thead th:not(.edu-no-print)').length)
    .toBe(table.querySelectorAll('tfoot td:not(.edu-no-print)').length);
  if (process.env.EDUOPS_PRINT_FIXTURES === '1') {
    const dir = 'target/print';
    mkdirSync(dir, { recursive: true });
    const styles = [...document.head.querySelectorAll('style')].map(s => s.outerHTML).join('');
    const css = readFileSync('src/theme/warm.css', 'utf8');
    writeFileSync(dir + '/' + name + '.html', '<!doctype html><html lang="ko"><meta charset="utf-8">'
      + '<title>' + name + '</title>' + styles + '<style>' + css + '</style><body>' + container.innerHTML + '</body></html>');
  }
}, 60000);
