import { createServer } from 'node:http';
import { once } from 'node:events';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { App } from '../src/App';
import { clearCachedCsrf } from '../src/api/client';

let server;
afterEach(async () => {
  cleanup();
  vi.unstubAllGlobals();
  clearCachedCsrf();
  if (server?.listening) {
    const closed = once(server, 'close');
    server.close();
    server.closeAllConnections();
    await closed;
  }
});

async function submitLogin(tokenResponse) {
  const requests = [];
  let loggedIn = false;
  server = createServer((req, res) => {
    requests.push(req.method + ' ' + req.url);
    req.resume();
    res.setHeader('Content-Type', 'application/json');
    if (req.url === '/api/auth/me') {
      if (!loggedIn) {
        res.writeHead(401).end(JSON.stringify({ code: 'UNAUTHORIZED', message: '로그인 필요' }));
      } else {
        res.end(JSON.stringify({
          userId: 'fixture', loginId: 'employee', displayName: '테스트 직원', roles: [], permissions: [],
          mustChangePassword: false, businessDate: '2026-12-11', businessYear: 2026, seasonCode: 'SECOND_HALF',
        }));
      }
    } else if (req.url === '/api/auth/csrf') {
      tokenResponse(res);
    } else if (req.url === '/api/auth/login' && req.headers['x-xsrf-token'] === 'fixture-token') {
      // The session exists on the server, but the response never reaches the client.
      req.on('end', () => {
        loggedIn = true;
        res.destroy();
      });
    } else {
      res.writeHead(400).end('{}');
    }
  });
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  const origin = 'http://127.0.0.1:' + server.address().port;
  const httpFetch = globalThis.fetch;
  vi.stubGlobal('fetch', (path, init) => httpFetch(origin + path, init));
  window.history.replaceState(null, '', '/course-runs?year=2025');
  render(<App />);
  fireEvent.change(await screen.findByLabelText('아이디', {}, { timeout: 5000 }), { target: { value: 'employee' } });
  fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'fixture-password' } });
  fireEvent.click(screen.getByRole('button', { name: '로그인' }));
  return requests;
}

it('recovers a dropped login response with a single POST and one session check', async () => {
  const requests = await submitLogin((res) => res.end(JSON.stringify({
    token: 'fixture-token', headerName: 'X-XSRF-TOKEN',
  })));
  expect(await screen.findByText('접근 권한 없음 (403)', {}, { timeout: 10000 })).toBeVisible();
  expect(window.location.search).toBe('?year=2025');
  expect(requests).toEqual(['GET /api/auth/me', 'GET /api/auth/csrf', 'POST /api/auth/login', 'GET /api/auth/me']);
});

it.each([
  ['unavailable', (res) => res.writeHead(503).end('{}')],
  ['disconnected', (res) => res.destroy()],
  ['empty', (res) => res.end('{}')],
])('keeps the login form and sends no credentials when token preparation is %s', async (_, respond) => {
  const requests = await submitLogin(respond);
  const alert = await screen.findByRole('alert', {}, { timeout: 5000 });
  expect(alert).toHaveTextContent('로그인 준비에 실패했습니다. 연결 상태를 확인하고 다시 시도해 주세요.');
  expect(requests).toEqual(['GET /api/auth/me', 'GET /api/auth/csrf']);
  expect(screen.getByLabelText('아이디')).toHaveValue('employee');
  expect(screen.getByLabelText('비밀번호')).toHaveValue('');
});

it('gets a fresh token and completes login only after the employee retries', async () => {
  let attempts = 0;
  const requests = await submitLogin((res) => {
    if (++attempts === 1) res.writeHead(503).end('{}');
    else res.end(JSON.stringify({ token: 'fixture-token', headerName: 'X-XSRF-TOKEN' }));
  });
  await screen.findByRole('alert', {}, { timeout: 5000 });
  expect(requests).toEqual(['GET /api/auth/me', 'GET /api/auth/csrf']);
  fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'fixture-password' } });
  fireEvent.click(screen.getByRole('button', { name: '로그인' }));
  expect(await screen.findByText('접근 권한 없음 (403)', {}, { timeout: 10000 })).toBeVisible();
  expect(requests).toEqual([
    'GET /api/auth/me', 'GET /api/auth/csrf', 'GET /api/auth/csrf', 'POST /api/auth/login', 'GET /api/auth/me',
  ]);
});
