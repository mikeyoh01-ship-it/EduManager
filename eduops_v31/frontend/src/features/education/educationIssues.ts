export const educationIssues = [
  { value: 'UNSETTLED', label: '종료 후 미정산', count: 'unsettledCount', source: 'COURSE_RUN' },
  { value: 'UNPAID', label: '종료 후 미지급', count: 'unpaidCount', source: 'INSTRUCTOR_PAYMENT' },
  { value: 'PAYMENT_MISMATCH', label: '지급 원장 불일치', count: 'paymentMismatchCount', source: 'INSTRUCTOR_PAYMENT' },
  { value: 'BOOK_MISMATCH', label: '교재비 차이', count: 'bookMismatchCount', source: 'BOOK_ORDER' },
] as const;
