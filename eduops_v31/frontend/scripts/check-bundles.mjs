import assert from 'node:assert/strict';
import { gzipSync } from 'node:zlib';
import { build } from 'vite';

const { output } = await build({ build: { write: false }, logLevel: 'warn' });
const notices = output.find(item => item.fileName === 'THIRD-PARTY-NOTICES.txt');
assert.ok(notices);
for (const text of ['2017 sudodoki', 'Ant UED', 'Apache ECharts', 'Mike Bostock']) {
  assert.ok(notices.source.includes(text), 'Missing notice: ' + text);
}
const chunks = output.filter((item) => item.type === 'chunk');
const byName = new Map(chunks.map((chunk) => [chunk.fileName, chunk]));
function collectStaticImports(chunk, seen = new Set()) {
  if (seen.has(chunk)) return seen;
  seen.add(chunk);
  for (const file of chunk.imports) collectStaticImports(byName.get(file), seen);
  return seen;
}
const initial = collectStaticImports(chunks.find((chunk) => chunk.isEntry));

const bytes = (chunk) => Buffer.byteLength(chunk.code);
function report(name, files) {
  const total = (measure) => [...files].reduce((sum, chunk) => sum + measure(chunk), 0);
  console.log(name, 'JS bytes', total(bytes), 'gzip', total((chunk) => gzipSync(chunk.code).length));
}
report('Initial', initial);
for (const route of ['LoginPage', 'AuthenticatedRoutes']) {
  const entry = chunks.find((chunk) => chunk.moduleIds.some((id) => id.endsWith('/' + route + '.tsx')));
  assert.ok(entry && !initial.has(entry), route + ' should be deferred');
  const files = collectStaticImports(entry, new Set(initial));
  report(route, files);
  if (route === 'LoginPage') {
    const deferred = [...files].flatMap((chunk) => chunk.moduleIds)
      .filter((id) => /\/node_modules\/(react-router(?:-dom)?|dayjs)\//.test(id));
    assert.deepEqual(deferred, [], 'Keep business routing and date handling out of the login screen');
  }
  assert.ok(![...files].some((chunk) => chunk.moduleIds.some((id) => id.endsWith('/ForcePasswordChangeModal.tsx'))),
    'Load password form only when required');
}
console.log('Largest JS file in bytes', Math.max(...chunks.map(bytes)));
const eager = [...initial].flatMap((chunk) => chunk.moduleIds)
  .filter((id) => /\/(LoginPage|AuthenticatedRoutes)\.tsx$|\/node_modules\/(echarts|zrender)\//.test(id));
assert.deepEqual(eager, [], 'Session check should load neither route nor the chart libraries');
assert.deepEqual(chunks.filter((chunk) => bytes(chunk) > 500_000).map((chunk) => chunk.fileName), [],
  'JS files above the default Vite warning threshold');
