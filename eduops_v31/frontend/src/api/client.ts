import type { ApiErrorResponse } from '../types/api';

export class ApiClientError extends Error {
  readonly status: number;
  readonly code: string;
  readonly fieldErrors: Record<string, string>;
  readonly requestId: string;

  constructor(status: number, payload: ApiErrorResponse) {
    super(payload.message || '요청 처리에 실패했습니다.');
    this.status = status;
    this.code = payload.code || 'UNKNOWN_ERROR';
    this.fieldErrors = payload.fieldErrors || {};
    this.requestId = payload.requestId || '';
  }
}

interface CsrfTokenInfo {
  token: string;
  headerName: string;
}

let cachedCsrf: CsrfTokenInfo | null = null;
let onUnauthorizedHandler: (() => void) | null = null;

export function setUnauthorizedHandler(handler: (() => void) | null): void {
  onUnauthorizedHandler = handler;
}

export function clearCachedCsrf(): void {
  cachedCsrf = null;
}

function readCookie(name: string): string | null {
  const match = document.cookie
    .split('; ')
    .find((row) => row.startsWith(`${name}=`));
  return match ? decodeURIComponent(match.split('=')[1]) : null;
}

export async function ensureCsrfToken(): Promise<CsrfTokenInfo> {
  if (cachedCsrf?.token) {
    return cachedCsrf;
  }
  const resp = await fetch('/api/auth/csrf', {
    method: 'GET',
    credentials: 'include',
  });
  if (!resp.ok) {
    throw new Error('보안 토큰(CSRF)을 가져오지 못했습니다.');
  }
  const data = (await resp.json()) as { token: string; headerName: string };
  cachedCsrf = {
    token: readCookie('XSRF-TOKEN') || data.token,
    headerName: data.headerName || 'X-XSRF-TOKEN',
  };
  return cachedCsrf;
}

const MUTATING_METHODS = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);

export async function apiRequest<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method || 'GET').toUpperCase();
  const headers = new Headers(init.headers || {});
  if (init.body && !(init.body instanceof FormData) && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }

  if (MUTATING_METHODS.has(method)) {
    const csrf = await ensureCsrfToken();
    headers.set(csrf.headerName, readCookie('XSRF-TOKEN') || csrf.token);
  }

  const resp = await fetch(path, {
    ...init,
    method,
    headers,
    credentials: 'include',
  });

  if (resp.status === 401 && !path.startsWith('/api/auth/login') && onUnauthorizedHandler) {
    cachedCsrf = null;
    onUnauthorizedHandler();
  }

  if (!resp.ok) {
    let payload: ApiErrorResponse = {
      code: 'HTTP_' + resp.status,
      message: '요청 처리 중 오류가 발생했습니다.',
      fieldErrors: {},
      requestId: resp.headers.get('X-Request-Id') || '',
    };
    try {
      payload = (await resp.json()) as ApiErrorResponse;
    } catch {
      // keep fallback payload
    }
    throw new ApiClientError(resp.status, payload);
  }

  if (resp.status === 204) {
    return undefined as T;
  }
  if (method === 'DELETE') {
    const body = await resp.text();
    return body ? (JSON.parse(body) as T) : (undefined as T);
  }
  return (await resp.json()) as T;
}
