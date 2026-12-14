import { useRef } from 'react';

export function gridCsvUrl(endpoint: string, applied: URLSearchParams, columns: string[]) {
  const params = new URLSearchParams(applied);
  params.delete('page');
  params.delete('size');
  params.delete('columns');
  for (const key of columns) params.append('columns', key);
  return `${endpoint}/export?${params}`;
}

// Capture only successful list requests. Editing an unsubmitted search must not change the download.
export function useGridCsv(endpoint: string) {
  const applied = useRef<URLSearchParams | null>(null);
  return {
    rememberQuery(params: URLSearchParams) {
      applied.current = new URLSearchParams(params);
    },
    onExportCsv(columns: string[]) {
      if (!applied.current || !columns.length) return;
      const link = document.createElement('a');
      link.href = gridCsvUrl(endpoint, applied.current, columns);
      link.download = '';
      link.click();
    },
  };
}
