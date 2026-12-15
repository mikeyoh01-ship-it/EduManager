// Read back both cancellations after the concurrent requests have completed.
const assert = require('node:assert/strict');

async function checkTax(page, role, snapshot) {
  const states = [[1, '납부 완료'], [2, '재검토 필요'], [3, '지급이 완료되고 원천징수액이 있는 건만 기록할 수 있습니다.'], [7, '신고 대기']];
  for (const [id, status] of states) {
    const row = page.getByRole('row').filter({ hasText: 'QA tax ' + id });
    await row.waitFor();
    const open = row.getByRole('button', { name: '신고·납부', exact: true });
    if (role === 'auditor') {
      assert.equal(await open.count(), 0);
      continue;
    }
    await open.click();
    const dialog = page.getByRole('dialog');
    await dialog.getByText(status, { exact: true }).waitFor();
    const editable = role === 'finance' && id === 7;
    assert.equal(await dialog.getByRole('button', { name: /기록 저장/ }).count(), Number(editable));
    if (id === 1) {
      await dialog.getByText('30,000', { exact: true }).waitFor();
      await dialog.getByText('3,000', { exact: true }).waitFor();
    }
    if (role === 'finance' && id <= 2) await snapshot('tax-' + id);
    await dialog.getByRole('button', { name: /Close|닫기/i }).click();
    await dialog.waitFor({ state: 'hidden' });
  }
  console.log('Tax browser checks passed for ' + role);
}

module.exports = async (page, origin, snapshot, stage) => {
  const button = name => page.getByRole('button', { name, exact: true });
  const login = page.getByPlaceholder('직원 아이디');
  await page.goto(origin);
  for (const role of ['finance', 'approver', 'auditor']) {
    await login.fill(role + 'qa');
    await page.getByPlaceholder('비밀번호 (12자 이상)').fill('review-only-qa');
    await button('로그인').click();
    await button('강사료 지급현황').click();
    const year = page.getByRole('spinbutton', { name: '업무연도' });
    if (await year.inputValue() !== '2026') {
      await year.fill('2026');
      await year.press('Enter');
    }
    await page.getByRole('combobox', { name: '분기' }).press('ArrowDown');
    await page.locator('.ant-select-item-option-content').filter({ hasText: /^동계$/ }).click();
    if (stage === 'tax') {
      await checkTax(page, role, snapshot);
      await button('로그아웃').click();
      await login.waitFor();
      continue;
    }
    const row = page.getByRole('row').filter({ hasText: 'QA workflow' });
    await row.getByText('승인', { exact: true }).first().waitFor();
    assert.equal(await button('이체 확인').count(), Number(role === 'finance'));
    assert.equal(await button('이체 이력').count(), Number(role !== 'auditor'));
    if (role !== 'auditor') {
      await button('이체 이력').click();
      const dialog = page.getByRole('dialog');
      await dialog.getByText(/QA-FIRST/).waitFor();
      await dialog.getByText(/QA-LAST/).waitFor();
      assert.equal(await dialog.getByText(/취소 ·/).count(), 2);
      assert.equal(await button('이체 기록 취소').count(), 0);
      if (role === 'finance') await snapshot('payment-reversals');
      await dialog.getByRole('button', { name: /Close|닫기/i }).click();
      await dialog.waitFor({ state: 'hidden' });
    } else {
      assert.doesNotMatch(await row.innerText(), /117,?000|QA-FIRST|QA-LAST/);
    }
    await button('로그아웃').click();
    await login.waitFor();
    console.log('Payment browser checks passed for ' + role);
  }
};
