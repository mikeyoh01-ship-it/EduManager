// Read only the JSON snapshot in the local V2.3 reference. Never execute its scripts.
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

const expected = { 교육현황: 173, 교재현황: 101, 강사현황: 38, '플랫폼 도입현황': 10, '강사료 지급현황': 106 };
const text = value => String(value ?? '').trim();
// Preserve the long decimals in the reference. Never round to fit a target column.
const unit = 10n ** 18n;

export function snapshot(html) {
  const matches = [...html.matchAll(/\bconst\s+original\s*=\s*(?=\{)/g)];
  if (matches.length !== 1) throw new Error('Invalid reference snapshot');
  const start = matches[0].index + matches[0][0].length;
  let quoted = false, depth = 0;
  for (let i = start; i < html.length; i++) {
    const c = html[i];
    if (quoted && c === '\\') { i++; continue; }
    if (c === '"') quoted = !quoted;
    if (quoted) continue;
    if (c === '{') depth++;
    if (c === '}' && --depth === 0) {
      if (!/^\s*;/.test(html.slice(i + 1))) break;
      try { return JSON.parse(html.slice(start, i + 1)); } catch { break; }
    }
  }
  throw new Error('Invalid reference snapshot');
}

function amount(value) {
  const match = /^(-?)(\d{1,18})(?:\.(\d{1,18}))?$/.exec(text(value));
  if (!match) return null;
  return (match[1] ? -1n : 1n) * BigInt(match[2] + (match[3] ?? '').padEnd(18, '0'));
}

export function paymentFlags(row) {
  const values = [row.기본금액, row.교안제작비, row.실비, row.원천징수액, row.원본실지급액].map(amount);
  const [base, materials, expenses, withheld, original] = values;
  const invalid = values.includes(null);
  const fractional = values.some(v => v !== null && v % unit !== 0n);
  const mismatch = !invalid && base + materials + expenses - withheld !== original;
  return { invalid, fractional, mismatch, review: invalid || fractional || mismatch };
}

export function inventory(rows) {
  const sources = new Set(), contents = new Set();
  let missingSource = 0, repeatedSource = 0, repeatedContent = 0;
  for (const row of rows) {
    const source = text(row.원본);
    if (!source) missingSource++;
    else if (sources.has(source)) repeatedSource++;
    sources.add(source);
    const fields = Object.keys(row).filter(k => k !== '원본').sort().map(k => [k, row[k]]);
    const key = JSON.stringify(fields);
    if (contents.has(key)) repeatedContent++;
    contents.add(key);
  }
  return { count: rows.length, missingSource, repeatedSource, repeatedContent };
}

export function reconcile(data) {
  const groups = {};
  for (const [name, count] of Object.entries(expected)) {
    if (!Array.isArray(data[name])) throw new Error('Missing group');
    groups[name] = { expected: count, ...inventory(data[name]) };
  }
  const courses = data.과정관리;
  const byCode = new Map(), linked = new Set();
  let incomplete = 0;
  for (const course of courses) {
    const code = text(course.과정코드);
    if (!code || !text(course.과정명) || !text(course.버전)) incomplete++;
    // An ambiguous code cannot identify a candidate, regardless of input order.
    byCode.set(code, byCode.has(code) ? null : course);
  }
  let unlinked = 0, whitespaceOnly = 0;
  for (const r of data.교육현황) {
    const c = byCode.get(text(r.과정코드));
    if (!c || !text(r.과정코드) || !text(r.과정명) || !text(r.과정버전) ||
        text(c.과정명) !== text(r.과정명) || text(c.버전) !== text(r.과정버전)) unlinked++;
    else {
      linked.add(c);
      if (c.과정명 !== r.과정명) whitespaceOnly++;
    }
  }
  const unused = courses.length - linked.size;
  const payments = data['강사료 지급현황'];
  const flags = payments.map(paymentFlags);
  const countFlag = name => flags.filter(f => f[name]).length;
  const distribution = (field, labels) => Object.fromEntries(labels.map(label =>
    [label, payments.filter(p => p[field] === label).length]));
  let unchecked = 0, mismatch = 0, fractional = 0;
  for (const r of data.교재현황) {
    const values = [r.부수, r.단가, r.합계].map(amount);
    if (values.some(v => v !== null && v % unit !== 0n)) fractional++;
    if (values.includes(null) || values[0] <= 0n || values[0] % unit !== 0n || values[1] < 0n) unchecked++;
    else if (values[0] * values[1] !== values[2] * unit) mismatch++;
  }
  const count = Object.values(groups).reduce((n, g) => n + g.count, 0);
  return {
    scope: 'V2.3_REFERENCE_ONLY', count, groups,
    countsMatch: Object.values(groups).every(g => g.count === g.expected) && courses.length === 62,
    courses: { count: courses.length, duplicateCodes: courses.length - byCode.size, incomplete,
      unlinked, unused, whitespaceOnly, linksMatch: !incomplete && !unlinked && !unused },
    unconfirmedInstructorFees: data.교육현황.filter(r => text(r['강사료 단가 확인'])).length,
    books: { unchecked, mismatch, fractional },
    missingContractPeriods: data['플랫폼 도입현황'].filter(r => !text(r.계약기간)).length,
    payments: {
      seasons: distribution('교육분기', ['동계', '상반기', '하계', '하반기']),
      taxLabels: distribution('세무구분', ['3.3%', '8.8%', '법인·사업자 검토']),
      markedOnly: payments.filter(r => r.상태 === '원본 지급표시 O').length,
      invalid: countFlag('invalid'), fractional: countFlag('fractional'),
      mismatch: countFlag('mismatch'), amountReview: countFlag('review'),
    },
  };
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    const input = readFileSync(new URL('../../local-reference/ui_reference_v23.html', import.meta.url));
    const report = reconcile(snapshot(input.toString('utf8')));
    console.log(JSON.stringify({ sha256: createHash('sha256').update(input).digest('hex'), ...report }, null, 2));
    if (!report.countsMatch || !report.courses.linksMatch) process.exitCode = 1;
  } catch {
    console.error('참조본 파일 및 JSON 구조를 확인하세요. 원문은 출력하지 않습니다.');
    process.exitCode = 2;
  }
}
