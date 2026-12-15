// The disposable scheduler creates the notices before either browser stage.
const assert = require('node:assert/strict');

module.exports = async (page, origin, snapshot, stage) => {
  const button = name => page.getByRole('button', { name, exact: true });
  const login = page.getByPlaceholder('직원 아이디');
  const rows = page.getByRole('row');
  const tasks = rows.filter({ hasText: '플랫폼 갱신' });
  const contract = name => rows.filter({ hasText: name });
  const notice = (name, days) => contract(name).filter({ hasText: '플랫폼 갱신 · ' + days + '일 전' });
  async function load(path, action, mine = false) {
    const [response] = await Promise.all([
      page.waitForResponse(res => {
        const url = new URL(res.url());
        return url.pathname === '/api/' + path && (url.searchParams.get('mine') === 'true') === mine;
      }), action()
    ]);
    assert.equal(response.status(), 200);
    return (await response.json()).rows;
  }
  await page.goto(origin);
  for (const role of stage === 'renewal' ? ['viewer', 'staff'] : ['staff', 'finance']) {
    await login.fill(role + 'qa');
    await page.getByPlaceholder('비밀번호 (12자 이상)').fill('review-only-qa');
    await button('로그인').click();
    await button('대시보드').waitFor();
    const platforms = await load('platform-contracts', () => button('플랫폼 도입현황').click());
    assert.equal(platforms.length, role === 'viewer' ? 0 : 7);
    if (role !== 'viewer') {
      for (const days of [60, 30, 7]) {
        await contract('QA D' + String(days).padStart(2, '0')).getByText('종료 ' + days + '일 전', { exact: true }).waitFor();
      }
      assert.equal(await page.getByText(/^종료 \d+일 전$/).count(), 3);
    }
    const all = await load('tasks', () => button('업무 체크리스트').click());
    assert.equal(all.length, role === 'viewer' ? 0 : 6);
    const mine = await load('tasks', () => page.getByRole('checkbox', { name: '내 담당만' }).check(), true);
    const expected = role === 'viewer' ? 0 : stage === 'renewal' ? 6 : role === 'staff' ? 4 : 2;
    assert.equal(mine.length, expected);
    if (expected) {
      const owner = role.toUpperCase() + ' Fixture';
      assert.ok(mine.every(task => task.owner === owner));
      await tasks.filter({ hasText: owner }).nth(expected - 1).waitFor();
      if (stage === 'renewal') {
        const item = notice('QA D07', 60);
        await item.getByRole('button', { name: '상태 변경' }).click();
        const dialog = page.getByRole('dialog');
        await dialog.getByRole('combobox', { name: '변경할 업무 상태' }).press('ArrowDown');
        await page.locator('.ant-select-item-option-content').filter({ hasText: /^완료$/ }).click();
        await dialog.getByRole('button', { name: '저장' }).click();
        await dialog.waitFor({ state: 'hidden' });
        await item.getByText('완료', { exact: true }).waitFor();
      } else if (role === 'staff') {
        await notice('QA D07', 60).getByText('완료', { exact: true }).waitFor();
        await notice('QA D07', 7).waitFor({ state: 'hidden' });
      } else {
        for (const days of [7, 30]) await notice('QA D07', days).getByText('예정', { exact: true }).waitFor();
        await notice('QA D07', 60).waitFor({ state: 'hidden' });
      }
      assert.equal(await tasks.count(), expected);
      await snapshot(stage + '-' + role);
    }
    await button('로그아웃').click();
    await login.waitFor();
    console.log('Renewal ' + stage + ' ' + role + ' matched ' + expected + ' assigned notices');
  }
};
