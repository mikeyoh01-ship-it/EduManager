import { test } from 'node:test';
import assert from 'node:assert/strict';
import { snapshot, reconcile, paymentFlags, inventory } from '../check-candidates.mjs';

const payment = { 기본금액: '100', 교안제작비: '3', 실비: '1', 원천징수액: '1.3', 원본실지급액: '102.7' };

test('extracts only literal JSON and does not expose bad input', () => {
  assert.deepEqual(snapshot('const original = {"test":"}; \\" {"}; throw Error();'), { test: '}; " {' });
  for (const html of ['const original = {secret};', 'const original = {} + secret;', 'const original={}; const original={};']) {
    assert.throws(() => snapshot(html), { message: 'Invalid reference snapshot' });
  }
});

test('keeps fractional amounts exact and distinguishes absent values from zero', () => {
  assert.deepEqual(paymentFlags(payment), { invalid: false, fractional: true, mismatch: false, review: true });
  assert.equal(paymentFlags({ ...payment, 실비: '' }).invalid, true);
  assert.equal(paymentFlags({ ...payment, 실비: '0' }).mismatch, true);
  assert.equal(paymentFlags({ ...payment, 원본실지급액: '102.700000000001' }).mismatch, true);
  assert.equal(paymentFlags({ ...payment, 원천징수액: '1', 원본실지급액: '103' }).review, false);
});

test('reports repeated source and duplicate content independently', () => {
  assert.deepEqual(inventory([{ 원본: '1', x: 1 }, { x: 1, 원본: '2' }, { 원본: '2', x: 2 }, { x: 3 }]),
    { count: 4, repeatedContent: 1, repeatedSource: 1, missingSource: 1 });
});

function reference() {
  const rows = count => Array.from({ length: count }, (_, i) => ({ 원본: String(i) }));
  const courses = rows(62).map((_, i) => ({ 과정코드: 'C' + i, 과정명: 'fixture-' + i, 버전: '1' }));
  return {
    과정관리: courses,
    교육현황: rows(173).map((row, i) => ({ ...row, ...courses[i % 62], 과정버전: '1' })),
    교재현황: rows(101), 강사현황: rows(38), '플랫폼 도입현황': rows(10), '강사료 지급현황': rows(106),
  };
}

test('matching totals cannot mask duplicate course codes or ambiguous links', () => {
  const data = reference();
  assert.equal(reconcile(data).courses.linksMatch, true);
  data.과정관리[0].과정코드 = ' C1 ';
  for (const order of [data.과정관리, [...data.과정관리].reverse()]) {
    const report = reconcile({ ...data, 과정관리: order });
    assert.equal(report.countsMatch, true);
    assert.equal(report.courses.linksMatch, false);
    assert.equal(report.courses.duplicateCodes, 1);
    assert.equal(report.courses.unlinked, 6);
    assert.doesNotMatch(JSON.stringify(report), /fixture-/);
  }
});

test('requires complete and referenced candidates even if every education row resolves', () => {
  const data = reference();
  for (const row of data.교육현황) {
    if (row.과정코드 === 'C0') Object.assign(row, data.과정관리[1]);
  }
  const report = reconcile(data);
  assert.equal(report.courses.unlinked, 0);
  assert.equal(report.courses.unused, 1);
  assert.equal(report.courses.linksMatch, false);
  for (const field of ['과정코드', '과정명', '버전']) {
    const invalid = reference();
    invalid.과정관리[1][field] = ' ';
    assert.equal(reconcile(invalid).courses.incomplete, 1);
    assert.equal(reconcile(invalid).courses.linksMatch, false);
  }
});

test('summarizes without row data and separates whitespace, broken links and amount holds', () => {
  const course = { 과정코드: 'private-code', 과정명: 'private-name', 버전: '1' };
  const report = reconcile({
    과정관리: [course],
    교육현황: [{ ...course, 과정명: ' private-name ', 과정버전: '1' }, { ...course, 과정버전: '2' }],
    강사현황: [], '플랫폼 도입현황': [], '강사료 지급현황': [payment, { ...payment, 실비: '0' }],
    교재현황: [{ 부수: '2', 단가: '1.000000000001', 합계: '2.000000000002' },
      { 부수: '3', 단가: '2', 합계: '7' }, { 부수: '1', 단가: '', 합계: '0' }],
  });
  assert.equal(report.countsMatch, false);
  assert.equal(report.courses.whitespaceOnly, 1);
  assert.equal(report.courses.unlinked, 1);
  assert.deepEqual(report.books, { unchecked: 1, mismatch: 1, fractional: 1 });
  assert.equal(report.payments.amountReview, 2);
  assert.doesNotMatch(JSON.stringify(report), /private-/);
});
