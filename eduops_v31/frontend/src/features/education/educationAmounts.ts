export function formatEducationWon(value: unknown): string {
  return typeof value === 'string' && /^-?\d+$/.test(value) ? BigInt(value).toLocaleString('ko-KR') : '—';
}
