// V51 baseline. Expectations are independent of the permissions returned at login.
const assert = require('node:assert/strict');
const base = ['대시보드', '교육현황'];
const operations = [...base, '교재현황', '강사현황', '플랫폼 도입현황', '업무 체크리스트', '기관별 이력', '과정관리'];
const payment = '강사료 지급현황';
const directory = ['직원 및 권한 관리', '역할 권한 매트릭스'];
const menus = {
  SUPER_ADMIN: [...operations, payment, ...directory, '엑셀 업로드', '이관 검토', '감사 이력'],
  VIEWER: operations,
  STAFF: [...operations, payment],
  ADMIN: [...operations, ...directory],
  FINANCE: [...base, '교재현황', '플랫폼 도입현황', payment, '업무 체크리스트', '기관별 이력'],
  APPROVER: [...base, payment],
  AUDITOR: [...base, payment, ...directory, '감사 이력'],
};
const routes = [
  ['엑셀 업로드', 'imports', 'excel-import/history'],
  ['이관 검토', 'migration', 'migration-review'],
  ['직원 및 권한 관리', 'users', 'users'],
  ['역할 권한 매트릭스', 'roles', 'roles'],
  ['감사 이력', 'audit', 'audit'],
];

async function checkCourseGrid(page, snapshot) {
  const main = page.getByRole('main');
  const keyword = main.getByPlaceholder('검색어 입력');
  const grid = main.locator('table.edu-table');
  const load = async (action, expected) => {
    const [response] = await Promise.all([
      page.waitForResponse(r => new URL(r.url()).pathname === '/api/course-runs'),
      action(),
    ]);
    assert.equal(response.status(), 200);
    const params = new URL(response.url()).searchParams;
    for (const [key, value] of Object.entries({ page: '1', year: '2026', season: 'WINTER', ...expected })) {
      assert.equal(params.get(key), value, key);
    }
    const data = await response.json();
    await main.getByText(new RegExp('^검색 결과 ' + data.totalCount + '건')).filter({ visible: true }).first().waitFor();
    assert.equal(await grid.getAttribute('aria-busy'), 'false');
  };
  await keyword.fill('no-match-1218');
  await load(() => keyword.press('Enter'), { keyword: 'no-match-1218' });
  await grid.getByText('검색 조건에 해당하는 데이터가 없습니다.').waitFor();
  await keyword.fill('  QA baseline  ');
  await load(() => main.getByRole('button', { name: '조회', exact: true }).click(), { keyword: 'QA baseline' });
  const delayed = main.getByRole('checkbox', { name: '정산 지연만' });
  await load(() => delayed.check(), { settlementDelayedOnly: 'true', keyword: 'QA baseline' });
  await load(() => delayed.uncheck(), { settlementDelayedOnly: null, keyword: 'QA baseline' });
  const sort = grid.getByRole('button', { name: '과정명', exact: true });
  for (const dir of ['asc', 'desc']) {
    await load(() => sort.click(), { sort: 'courseName,' + dir, keyword: 'QA baseline' });
    assert.equal(await grid.locator('th[aria-sort]').getAttribute('aria-sort'), dir + 'ending');
  }
  await grid.locator('tbody').getByText('QA baseline', { exact: true }).first().waitFor();
  await page.evaluate(() => { window.print = () => { window.printCalls = (window.printCalls ?? 0) + 1; }; });
  await main.getByRole('button', { name: /인쇄/ }).click();
  assert.equal(await page.evaluate(() => window.printCalls), 1);
  await snapshot('grid-course-search');
  await keyword.fill('');
  await load(() => keyword.press('Enter'), { keyword: null });
  console.log('Course search, delayed filter, sorting and print button passed');
}

module.exports = async (page, origin, stage, snapshot) => {
  const button = name => page.getByRole('button', { name, exact: true });
  const login = page.getByPlaceholder('직원 아이디');
  const restricted = /PRIVATE|26건 · 351원|지급 1번 · 1시트 2행|검토 대상 1건/;
  const checkApi = async (path, allowed) => {
    const { status, payload } = await page.evaluate(async url => {
      const response = await fetch(url, { cache: 'no-store', redirect: 'error', signal: AbortSignal.timeout(12000) });
      return { status: response.status, payload: response.status === 403 ? await response.json() : null };
    }, origin + path);
    assert.equal(status, allowed ? 200 : 403, path + ' status ' + status);
    if (!allowed) {
      assert.ok(payload.code);
      assert.doesNotMatch(JSON.stringify(payload), /PRIVATE|reviewqa|reviewerId|password_hash|contractedInstructorFee|evidenceId|stackTrace/i);
    }
  };
  const initial = await page.goto(origin, { waitUntil: 'domcontentloaded', timeout: 45000 });
  assert.equal(initial.status(), 200, 'Role review application entry');
  await login.waitFor({ timeout: 45000 });
  for (const role of stage === 'extraGrant' ? ['VIEWER'] : Object.keys(menus)) {
    const account = role === 'SUPER_ADMIN' ? 'reviewqa' : role.toLowerCase() + 'qa';
    const finance = ['SUPER_ADMIN', 'ADMIN', 'FINANCE', 'APPROVER'].includes(role);
    console.log('Role ' + role + ' ' + stage);
    await login.fill(account);
    await page.getByPlaceholder('비밀번호 (12자 이상)').fill('review-only-qa');
    await button('로그인').click();
    await page.getByText('(' + account + ')', { exact: true }).waitFor();
    assert.deepEqual((await page.locator('nav button').allTextContents()).sort(), [...menus[role]].sort());
    if (role !== 'SUPER_ADMIN') assert.doesNotMatch(await page.locator('body').innerText(), restricted);
    await button('대시보드').click();
    await page.getByText(finance ? '교육 매출' : '대시보드의 재무 현황을 보려면 재무 조회 권한이 필요합니다.',
      { exact: true }).first().waitFor();
    if (!finance) assert.doesNotMatch(await page.locator('main').innerText(), /교육 매출|세전 계약 강사료|플랫폼 계약 매출/);
    await checkApi('/api/dashboard/education-finance', finance);
    for (const [label, route, resource] of routes) {
      const allowed = menus[role].includes(label);
      await checkApi('/api/admin/' + resource, allowed);
      if (!allowed) {
        await page.goto(origin + '/admin/' + route);
        await page.getByText('접근 권한 없음 (403)', { exact: true }).waitFor();
        assert.doesNotMatch(await page.locator('main').innerText(), restricted);
        assert.equal(await page.getByRole('table').count(), 0);
        if (route === 'migration' && role === 'VIEWER') await snapshot(stage + '-denied');
      }
    }
    if (role === 'SUPER_ADMIN') {
      const main = page.getByRole('main');
      const screens = [
        ['기관별 이력', '/organization-history', '/api/organizations', main.getByRole('combobox', { name: '이력 조회 기관' })],
        ['과정관리', '/admin/courses', '/api/admin/courses', button('과정 등록')],
        ['직원 및 권한 관리', '/admin/users', '/api/admin/users', button('신규 직원 등록')],
        ['역할 권한 매트릭스', '/admin/roles', '/api/admin/roles', main.getByRole('combobox', { name: '대상 역할 선택' })],
        ['감사 이력', '/admin/audit', '/api/admin/audit', main.getByText('수행자', { exact: true }).filter({ visible: true }).first()],
      ];
      for (const [label, route, endpoint, marker] of screens) {
        const [response] = await Promise.all([
          page.waitForResponse(r => new URL(r.url()).pathname === endpoint && r.request().method() === 'GET'),
          page.locator('nav').getByRole('button', { name: label, exact: true }).click(),
        ]);
        assert.equal(response.status(), 200, label);
        await marker.waitFor();
        assert.equal(new URL(page.url()).pathname, route);
        assert.equal(await page.locator('nav button.active').innerText(), label);
        if (route === '/organization-history') {
          await marker.click();
          const option = page.locator('.ant-select-item-option-content').filter({ hasText: /^QA organization$/ });
          for (const [name, resource] of [['교육', 'course-runs'], ['교재', 'book-orders'],
            ['플랫폼', 'platform-contracts'], ['강사료 지급', 'instructor-payments']]) {
            const tab = main.getByRole('tab', { name, exact: true });
            const [history] = await Promise.all([
              page.waitForResponse(r => new URL(r.url()).pathname === '/api/' + resource),
              (name === '교육' ? option : tab).click(),
            ]);
            assert.equal(history.status(), 200, name);
            assert.equal(new URL(history.url()).searchParams.get('organizationId'), '10000000-0000-4000-8000-000000000001');
            assert.equal(await tab.getAttribute('aria-selected'), 'true');
            await main.locator('table.edu-table[aria-busy="false"]:visible').first().waitFor();
            await main.getByText(/^검색 결과 [\d,]+건/).filter({ visible: true }).first().waitFor();
            console.log('Organization history loaded ' + resource);
          }
        }
        await snapshot('menu-' + route.split('/').pop());
        console.log('Menu checked ' + route);
      }
      await button('엑셀 업로드').click();
      const download = page.waitForEvent('download');
      await page.getByRole('link', { name: '양식 다운로드' }).click();
      const workbook = await download;
      assert.match(workbook.suggestedFilename(), /\.xlsx$/i);
      assert.equal(await workbook.failure(), null);
    }
    const editable = ['SUPER_ADMIN', 'ADMIN', 'STAFF'].includes(role);
    await page.goto(origin + '/course-runs?year=2026&season=WINTER');
    const row = page.getByRole('row').filter({ hasText: 'QA baseline' });
    await row.first().waitFor();
    if (role === 'SUPER_ADMIN') await checkCourseGrid(page, snapshot);
    assert.equal(await button('교육 개설 등록').count(), Number(editable));
    assert.equal(await row.getByRole('button', { name: '수정', exact: true }).count(), Number(editable));
    const csv = page.getByRole('button', { name: /CSV 다운로드/ });
    assert.equal(await csv.count(), Number(editable || role === 'FINANCE'));
    if (editable || role === 'FINANCE') {
      const [file] = await Promise.all([page.waitForEvent('download'), csv.click()]);
      assert.equal(await file.failure(), null);
      const text = await require('node:fs/promises').readFile(await file.path(), 'utf8');
      assert.match(text, /QA baseline/);
      if (!finance) assert.doesNotMatch(text, /732,?491/);
    }
    await row.getByRole('button', { name: '회차', exact: true }).click();
    const dialog = page.getByRole('dialog');
    await dialog.getByText('QA session', { exact: true }).waitFor();
    for (const name of ['회차 추가', '수정', '삭제']) {
      assert.equal(await dialog.getByRole('button', { name, exact: true }).count(), Number(editable), role + ' ' + name);
    }
    await dialog.getByRole('button', { name: /Close|닫기/i }).click();
    await dialog.waitFor({ state: 'hidden' });
    if (role === 'SUPER_ADMIN') {
      await button('이관 검토').click();
      await page.getByText('26건 · 351원', { exact: true }).waitFor();
    }
    await button('로그아웃').click();
    await login.waitFor();
    assert.doesNotMatch(await page.locator('body').innerText(), restricted);
    console.log('Role ' + role + ' passed');
  }
};
