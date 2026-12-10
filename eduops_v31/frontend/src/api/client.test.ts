import { afterEach, describe, expect, it, vi } from 'vitest';
import { apiRequest, clearCachedCsrf } from './client';

afterEach(() => {
  vi.unstubAllGlobals();
  clearCachedCsrf();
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
