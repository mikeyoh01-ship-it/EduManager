// Run after generating the synthetic HTML with grid-print.test.tsx.
const { chromium } = require('../target/browser-qa/node_modules/playwright');
const assert = require('node:assert/strict');
const path = require('node:path');
const { pathToFileURL } = require('node:url');

async function check(page, name, width) {
  await page.setViewportSize({ width, height: 900 });
  const issues = await page.locator('table.edu-table').evaluate(table => {
    const header = [...table.tHead.rows[table.tHead.rows.length - 1].cells];
    const errors = [];
    const bounds = header.map(th => th.getBoundingClientRect());
    for (const row of [...table.tBodies[0].rows, table.tFoot.rows[0]]) {
      if (row.cells.length !== header.length) errors.push('column count');
      for (const [i, cell] of [...row.cells].entries()) {
        const rect = cell.getBoundingClientRect();
        if (Math.abs(rect.left - bounds[i].left) > 1 || Math.abs(rect.right - bounds[i].right) > 1 ||
            getComputedStyle(cell).textAlign !== getComputedStyle(header[i]).textAlign) {
          errors.push('column ' + i);
        }
      }
    }
    if (document.documentElement.scrollWidth > innerWidth + 1) errors.push('page overflow');
    return [...new Set(errors)];
  });
  assert.deepEqual(issues, [], name + ' at ' + width + 'px: ' + issues.join(', '));
}

(async () => {
  const root = path.resolve(__dirname, '../target/print');
  const browser = await chromium.launch();
  try {
    const page = await browser.newPage({ locale: 'ko-KR', offline: true });
    for (const name of ['education', 'books', 'instructors', 'platform', 'payments', 'tasks', 'organizations', 'courses', 'audit']) {
      await page.goto(pathToFileURL(path.join(root, name + '.html')).href);
      await page.evaluate(() => document.fonts.ready);
      for (const width of [1280, 1440, 1920]) await check(page, name, width);
      await page.pdf({ path: path.join(root, name + '-a4.pdf'), format: 'A4', preferCSSPageSize: true,
        printBackground: true, displayHeaderFooter: false });
      console.log(name, 'aligned and printed');
    }
  } finally {
    await browser.close();
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
