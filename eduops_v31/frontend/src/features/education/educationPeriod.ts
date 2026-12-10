export const educationSeasons = [
  { value: 'WINTER', label: '동계' },
  { value: 'FIRST_HALF', label: '상반기' },
  { value: 'SUMMER', label: '하계' },
  { value: 'SECOND_HALF', label: '하반기' },
  { value: 'UNCLASSIFIED', label: '미분류' },
];

export function currentEducationPeriod() {
  const parts = new Intl.DateTimeFormat('en', {
    timeZone: 'Asia/Seoul', year: 'numeric', month: 'numeric',
  }).formatToParts(new Date());
  const year = Number(parts.find((part) => part.type === 'year')?.value);
  const month = Number(parts.find((part) => part.type === 'month')?.value);
  const season = month <= 2 ? 'WINTER' : month <= 5 ? 'FIRST_HALF' : month <= 8 ? 'SUMMER' : 'SECOND_HALF';
  return { year, season };
}
