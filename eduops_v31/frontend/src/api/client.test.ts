import { afterEach, describe, expect, it, vi } from 'vitest';
import { apiRequest, clearCachedCsrf, setUnauthorizedHandler } from './client';

afterEach(() => {
  vi.unstubAllGlobals();
  clearCachedCsrf();
  setUnauthorizedHandler(null);
});

it('cancels a pending logout token request before the POST is sent', async () => {
  const controller = new AbortController();
  const fetchRequest = vi.fn((_path: string, init: RequestInit) => new Promise<Response>((_, reject) => {
    init.signal?.addEventListener('abort', () => reject(init.signal?.reason));
  }));
  vi.stubGlobal('fetch', fetchRequest);
  const result = apiRequest('/api/auth/logout', { method: 'POST', signal: controller.signal });
  controller.abort();
  await expect(result).rejects.toMatchObject({ name: 'AbortError' });
  expect(fetchRequest).toHaveBeenCalledOnce();
  expect(fetchRequest.mock.calls[0][0]).toBe('/api/auth/csrf');
});

it('ignores a cancelled session response but handles a current 401', async () => {
  const onUnauthorized = vi.fn();
  setUnauthorizedHandler(onUnauthorized);
  vi.stubGlobal('fetch', vi.fn(async () => new Response(null, { status: 401 })));
  const controller = new AbortController();
  const previous = apiRequest('/api/auth/me', { signal: controller.signal });
  controller.abort();
  await expect(previous).rejects.toMatchObject({ status: 401 });
  expect(onUnauthorized).not.toHaveBeenCalled();
  await expect(apiRequest('/api/auth/me')).rejects.toMatchObject({ status: 401 });
  expect(onUnauthorized).toHaveBeenCalledOnce();
});

it('keeps the session when account reauthentication fails', async () => {
  const expired = vi.fn();
  setUnauthorizedHandler(expired);
  vi.stubGlobal('fetch', vi.fn()
    .mockResolvedValueOnce(Response.json({ token: 'token', headerName: 'X-XSRF-TOKEN' }))
    .mockResolvedValueOnce(Response.json({ code: 'REAUTHENTICATION_FAILED' }, { status: 401 })));
  await expect(apiRequest('/api/payees/p/secure-info/r/reveal', { method: 'POST' }))
    .rejects.toMatchObject({ code: 'REAUTHENTICATION_FAILED' });
  expect(expired).not.toHaveBeenCalled();
});

it('passes binary attachment responses through as blobs', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(new Response('test', {
    headers: { 'Content-Type': 'application/octet-stream' },
  })));
  const result = await apiRequest<Blob>('/api/attachments/fixture/download');
  expect(result.size).toBe(4);
});

describe('apiRequest DELETE', () => {
  const path = '/api/course-runs/run-id/assignments/assignment-id?version=1';

  function stubDelete(response: Response) {
    vi.stubGlobal('fetch', vi.fn()
      .mockResolvedValueOnce(Response.json({ token: 'token', headerName: 'X-XSRF-TOKEN' }))
      .mockResolvedValueOnce(response));
  }

  it('accepts an empty successful response', async () => {
    stubDelete(new Response(null, { status: 200 }));

    await expect(apiRequest<void>(path, { method: 'DELETE' })).resolves.toBeUndefined();
  });

  it('returns a JSON body when the endpoint includes one', async () => {
    stubDelete(Response.json({ deleted: true }));

    await expect(apiRequest<{ deleted: boolean }>(path, { method: 'DELETE' }))
      .resolves.toEqual({ deleted: true });
  });
});
