// Only run against the synthetic web listener created by verify-images.ps1.
const { chromium } = require('../../frontend/target/browser-qa/node_modules/playwright');
const assert = require('node:assert/strict');
const { randomUUID, X509Certificate, createHash } = require('node:crypto');
const { setTimeout: delay } = require('node:timers/promises');
const tls = require('node:tls');
const path = require('node:path');
const [origin, stage, publicCert, seconds] = process.argv.slice(2);
assert.match(origin, publicCert ? /^https:\/\/127\.0\.0\.1:\d+$/ : /^http:\/\/127\.0\.0\.1:\d+$/);

async function verifyTls() {
  const cert = new X509Certificate(Buffer.from(publicCert, 'base64'));
  assert.equal(cert.checkIP('127.0.0.1'), '127.0.0.1');
  await new Promise((resolve, reject) => {
    const socket = tls.connect({ host: '127.0.0.1', port: Number(new URL(origin).port),
      ca: cert.toString(), minVersion: 'TLSv1.2', rejectUnauthorized: true });
    socket.setTimeout(10000, () => socket.destroy(new Error('TLS handshake timed out')));
    socket.once('error', reject);
    socket.once('secureConnect', () => {
      if (!socket.authorized || !socket.getPeerCertificate().raw.equals(cert.raw)) {
        reject(new Error('Unexpected TLS certificate'));
      } else {
        console.log('Verified loopback certificate over ' + socket.getProtocol());
        resolve();
      }
      socket.end();
    });
  });
  const key = cert.publicKey.export({ type: 'spki', format: 'der' });
  const pin = createHash('sha256').update(key).digest('base64');
  return ['--ignore-certificate-errors-spki-list=' + pin];
}

async function check(browser) {
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'ko-KR' });
  const page = await context.newPage();
  page.setDefaultTimeout(12000);
  const errors = [];
  if (publicCert) page.on('request', request => {
    if (new URL(request.url()).protocol === 'http:') errors.push('Plaintext request');
  });
  page.on('pageerror', error => errors.push(error.name));
  const button = name => page.getByRole('button', { name, exact: true });
  const visible = text => page.getByText(text, { exact: true }).first().waitFor();
  const dialog = page.getByRole('dialog');
  const evidence = dialog.getByLabel('증빙 ID (UUID)');
  const snapshot = name => page.screenshot({
    path: path.resolve(__dirname, '../../frontend/target/browser-qa', name + '.png'), fullPage: true,
    animations: 'disabled'
  });
  try {
    if (stage === 'renewal' || stage === 'handover') {
      assert.ok(publicCert);
      await require('./check-renewals.cjs')(page, origin, snapshot, stage);
      assert.deepEqual(errors, []);
      return;
    }
    if (stage === 'payment' || stage === 'tax') {
      assert.ok(publicCert);
      await require('./check-payment.cjs')(page, origin, snapshot, stage);
      assert.deepEqual(errors, []);
      return;
    }
    if (stage === 'business') {
      assert.ok(publicCert);
      await require('./check-business.cjs')(page, origin);
      assert.deepEqual(errors, []);
      return;
    }
    if (stage === 'roles' || stage === 'extraGrant') {
      assert.ok(publicCert);
      await require('./check-roles.cjs')(page, origin, stage, snapshot);
      assert.deepEqual(errors, []);
      return;
    }
    const login = async () => {
      await page.getByPlaceholder('직원 아이디').fill('reviewqa');
      await page.getByPlaceholder('비밀번호 (12자 이상)').fill('review-only-qa');
      await button('로그인').click();
      await button('이관 검토').click();
      await visible('26건 · 351원');
    };
    await page.goto(origin);
    await login();
    if (stage === 'decide') {
      await visible('검토 필요');
      const stale = await context.newPage();
      stale.setDefaultTimeout(12000);
      await stale.goto(page.url());
      await stale.getByRole('button', { name: '검토', exact: true }).click();
      await stale.getByLabel('증빙 ID (UUID)').fill(randomUUID());
      await button('검토').click();
      await button('반려').click();
      await visible('증빙 ID를 UUID 형식으로 입력하세요.');
      await evidence.fill(randomUUID());
      await button('반려').click();
      await visible('지급 1번 · 1시트 2행의 반려 기록을 저장했습니다.');
      await stale.getByRole('button', { name: '반려', exact: true }).click();
      await stale.getByText(/검토 상태가 변경/).waitFor();
      await stale.getByRole('button', { name: '다시 조회' }).click();
      await stale.getByRole('cell', { name: '반려', exact: true }).waitFor();
      await stale.close();
      await button('검토').click();
      await visible(/^1차 반려/);
      assert.equal(await evidence.inputValue(), '');
      await evidence.fill(randomUUID());
      await button('승인').click();
      await visible('기관과 강사 ID, 과정 코드와 버전을 확인하세요.');
      await dialog.getByLabel('기관 ID').fill('A');
      assert.equal(await dialog.getByLabel(/강사 ID/).inputValue(), 'T2');
      await button('승인').click();
      await visible('이관 결과 대기');
      await page.reload();
      await visible('이관 결과 대기');
      await button('검토').click();
      await visible(/^2차 승인/);
      await dialog.getByText(/^2차 승인/).click();
      await visible('기관 A · 강사 T2');
      await snapshot('history');
      await dialog.getByText('닫기', { exact: true }).click();
    } else if (stage === 'matched') {
      await visible('이관 결과 일치');
      assert.equal(await page.getByRole('cell', { name: '0건 · 0원', exact: true }).count(), 2);
    } else if (stage === 'missing') {
      await visible('이관 결과 불일치');
      await visible('-1건 · -26원');
      await visible('누락 행');
      await visible('지급 26번 · 1시트 2행');
    } else {
      assert.equal(stage, 'invalid');
      await visible('이관 결과 파일 또는 승인 해시 확인 필요');
    }
    await dialog.waitFor({ state: 'hidden' });
    await snapshot(stage);
    if (publicCert && stage === 'invalid') {
      assert.ok(['60', '900'].includes(seconds));
      const refresh = async expected => {
        const result = page.waitForResponse(origin + '/api/admin/migration-review');
        await button('다시 조회').click();
        assert.equal((await result).status(), expected);
        if (expected === 200) await visible('26건 · 351원');
      };
      await page.reload();
      await visible('26건 · 351원');
      if (seconds === '60') {
        for (let i = 0; i < 2; i++) {
          await delay(35000);
          await refresh(200);
        }
        console.log('Active session renewed across original 60s deadline');
      }
      console.log('Waiting for idle expiration, timeout ' + seconds + 's');
      await delay(Number(seconds) * 1000 + 5000);
      await refresh(401);
      await page.getByPlaceholder('직원 아이디').waitFor();
      assert.equal(await button('이관 검토').count(), 0);
      await snapshot('expired');
      await login();
      console.log('Idle expiration, protected API denial and sign-in passed');
    }
    const other = publicCert && stage === 'matched' ? await context.newPage() : null;
    if (other) {
      await other.goto(page.url());
      await other.getByText('이관 결과 일치', { exact: true }).waitFor();
    }
    await button('로그아웃').click();
    await page.getByPlaceholder('직원 아이디').waitFor();
    if (other) {
      const denied = other.waitForResponse(origin + '/api/admin/migration-review');
      await other.getByRole('button', { name: '다시 조회' }).click();
      assert.equal((await denied).status(), 401);
      await other.getByPlaceholder('직원 아이디').waitFor();
      console.log('Logout invalidated the other tab');
    }
    assert.deepEqual(errors, []);
    console.log('Chromium ' + browser.version() + ' passed ' + stage);
  } catch (error) {
    await snapshot('failure');
    throw error;
  }
}

(async () => {
  const browser = await chromium.launch({ args: publicCert ? await verifyTls() : [] });
  try { await check(browser); } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
