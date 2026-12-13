export function formatAmount(value: unknown) {
  if (typeof value !== 'string') return '미확인';
  const [integer, fraction] = value.replace(/^-/, '').split('.');
  const sign = value.startsWith('-') ? '-' : '';
  return `${sign}${BigInt(integer).toLocaleString('ko-KR')}${fraction === undefined ? '' : `.${fraction}`}`;
}

// source_net retains four decimal places. Compare both values in ten-thousandths of a won.
function scaledWon(value: string) {
  const [whole, fraction = ''] = value.split('.');
  return BigInt(whole + fraction.padEnd(4, '0'));
}

export function amountsDiffer(value: string | null, expected: string | null) {
  return value != null && expected != null && scaledWon(value) !== scaledWon(expected);
}

export function transferBalance(expected: string | null, paid: string | null) {
  if (expected == null || !/^\d+$/.test(expected) || (paid != null && !/^\d+$/.test(paid))) return null;
  const balance = BigInt(expected) - BigInt(paid ?? '0');
  return balance > 0n ? balance : null;
}

export function comparedAmount(value: string | null, expected: string | null) {
  const amount = formatAmount(value);
  if (value == null || expected == null) return amount;
  const difference = scaledWon(value) - scaledWon(expected);
  if (difference === 0n) return amount;
  const absolute = difference < 0n ? -difference : difference;
  const whole = (absolute / 10000n).toLocaleString('ko-KR');
  const fraction = (absolute % 10000n).toString().padStart(4, '0').replace(/0+$/, '');
  const delta = `${difference < 0n ? '-' : '+'}${whole}${fraction ? '.' + fraction : ''}`;
  return <><span>{amount}</span><div style={{ color: 'var(--edu-late-text)' }}>예정 대비 {delta}원</div></>;
}
