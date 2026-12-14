import { readFileSync, readdirSync } from 'node:fs';
import { join } from 'node:path';

const read = file => readFileSync(file, 'utf8').trim();

// These two tarballs omit LICENSE. Keep the upstream attribution pinned to the reviewed version.
function fallback(root, name, version) {
  if (name === '@ant-design/icons-svg' && version === '4.6.0') {
    // https://github.com/ant-design/ant-design-icons/blob/master/LICENSE
    return read(join(root, 'node_modules/@ant-design/icons/LICENSE'));
  }
  if (name === 'toggle-selection' && version === '1.0.6') {
    // https://github.com/sudodoki/toggle-selection/blob/master/LICENSE
    const mit = read(join(root, 'node_modules/react/LICENSE'));
    const start = mit.indexOf('Permission is hereby granted');
    if (start >= 0) return 'MIT License\n\nCopyright (c) 2017 sudodoki <smd.deluzion@gmail.com>\n\n' + mit.slice(start);
  }
  throw new Error('Missing license for ' + name + '@' + version);
}

export function notices(root) {
  const sections = ['Third-party notices for production dependencies'];
  const lock = JSON.parse(read(join(root, 'package-lock.json')));
  for (const [path, entry] of Object.entries(lock.packages)) {
    if (!path || entry.dev) continue;
    const dir = join(root, path);
    const { name, version } = JSON.parse(read(join(dir, 'package.json')));
    if (version !== entry.version || !entry.license) throw new Error('Review dependency ' + path);
    const files = readdirSync(dir).filter(file => /^(licen[cs]e|copying|notice)(\..*)?$/i.test(file)).sort();
    if (!files.some(file => /^(licen[cs]e|copying)/i.test(file))) {
      sections.push(name + '@' + version + ' (' + entry.license + ')', fallback(root, name, version));
      continue;
    }
    if (name === 'echarts') files.push('licenses/LICENSE-d3');
    sections.push(name + '@' + version + ' (' + entry.license + ')', ...files.map(file => read(join(dir, file))));
  }
  return sections.join('\n\n') + '\n';
}
