// Interact with the disposable HTTPS fixture through check-browser.cjs.
const assert = require('node:assert/strict');
const { readFile } = require('node:fs/promises');

module.exports = async (page, origin) => {
  const button = name => page.getByRole('button', { name, exact: true });
  const login = page.getByPlaceholder('직원 아이디');
  await page.goto(origin);
  for (const role of ['review', 'admin', 'staff', 'finance', 'viewer', 'approver', 'auditor']) {
    const operator = ['review', 'admin', 'staff'].includes(role);
    const orders = operator || role === 'finance';
    const payment = ['review', 'finance'].includes(role);
    const payout = payment || role === 'approver';
    const read = orders || role === 'viewer';
    await login.fill(role + 'qa');
    await page.getByPlaceholder('비밀번호 (12자 이상)').fill('review-only-qa');
    await button('로그인').click();
    await button('대시보드').waitFor();
    const checks = [
      ['교재현황', '교재 주문 등록', 'QA workbook', read, orders, orders, orders],
      ['강사현황', '강사 등록', 'QA instructor', operator || role === 'viewer', operator, operator, operator],
      ['플랫폼 도입현황', '플랫폼 계약 등록', 'QA platform', read, operator, operator, orders],
      ['강사료 지급현황', '지급 초안 등록', 'QA draft', payout || ['staff', 'auditor'].includes(role),
        payment || role === 'staff', payment, payout],
    ];
    for (const [menu, create, marker, canRead, canCreate, canEdit, canDownload] of checks) {
      assert.equal(await button(menu).count(), Number(canRead), role + ' ' + menu);
      if (!canRead) continue;
      await button(menu).click();
      if (menu !== '강사현황') {
        const year = page.getByRole('spinbutton', { name: menu === '플랫폼 도입현황' ? '계약 연도' : '업무연도' });
        if (await year.inputValue() !== '2026') {
          await year.fill('2026');
          await year.press('Enter');
        }
      }
      if (menu === '강사료 지급현황') {
        await page.getByRole('combobox', { name: '분기' }).press('ArrowDown');
        await page.locator('.ant-select-item-option-content').filter({ hasText: /^동계$/ }).click();
      }
      const row = page.getByRole('row').filter({ hasText: marker }).first();
      await row.waitFor();
      assert.equal(await button(create).count(), Number(canCreate), role + ' ' + create);
      assert.equal(await row.getByRole('button', { name: '수정', exact: true }).count(), Number(canEdit), role + ' ' + menu);
      const csv = page.getByRole('button', { name: /CSV 다운로드/ });
      assert.equal(await csv.count(), Number(canDownload), role + ' ' + menu);
      if (['staff', 'viewer', 'auditor'].includes(role)) {
        assert.doesNotMatch(await page.locator('main').innerText(), /832,?49[123]/);
      }
      if (canDownload) {
        const [file] = await Promise.all([page.waitForEvent('download'), csv.click()]);
        assert.equal(await file.failure(), null);
        const data = await readFile(await file.path(), 'utf8');
        assert.ok(data.includes(marker), role + ' ' + menu);
        if (role === 'staff') assert.doesNotMatch(data, /832,?49[123]/);
      }
    }
    await button('로그아웃').click();
    await login.waitFor();
    console.log('Role ' + role + ' browser controls and downloads passed');
  }
};
