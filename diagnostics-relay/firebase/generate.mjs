import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';

if (process.argv.includes('--predeploy')) {
  const {checkProject} = await import('./functions/project.mjs');
  checkProject(process.env.GCLOUD_PROJECT, undefined);
}

const paths = execFileSync('git', ['ls-files', '-z', '--', '*/src/main/*.kt'], {
  cwd: new URL('../../', import.meta.url), encoding: 'utf8'
});
const names = new Set(paths.split('\0').map(path => path.split('/').pop().slice(0, -3))
  .filter(name => /^[A-Za-z][A-Za-z0-9_]{0,63}$/.test(name)));
if (!names.size) throw new Error('No tracked Kotlin sources');
const catalog = readFileSync(new URL('../../core/src/main/java/dev/echo/core/DeviceCatalog.kt', import.meta.url), 'utf8');
const pairs = new Set(['OTHER|OTHER']);
const declarations = catalog.match(/models: Map<String, Set<String>> = mapOf\(\r?\n([\s\S]*?)\r?\n\s*\)/)?.[1];
if (!declarations) throw new Error('Missing device catalog');
for (const line of declarations.split(/\r?\n/)) {
  const declaration = /^\s*"([A-Z0-9_-]{1,32})" to setOf\(([^)]+)\),?\s*$/.exec(line);
  if (!declaration) throw new Error('Malformed device declaration');
  const [, maker, entries] = declaration;
  if (pairs.has(`${maker}|OTHER`)) throw new Error('Duplicate or reserved manufacturer');
  pairs.add(`${maker}|OTHER`);
  for (const entry of entries.split(',')) {
    const match = /^"([A-Z0-9_-]{1,32})"$/.exec(entry.trim());
    if (!match) throw new Error('Malformed model catalog');
    pairs.add(`${maker}|${match[1]}`);
  }
}
if (pairs.size === 1) throw new Error('Empty model catalog');
writeFileSync(new URL('functions/sources.mjs', import.meta.url),
  `export default new Set(${JSON.stringify([...names].sort())});\n` +
  `export const devices = new Set(${JSON.stringify([...pairs].sort())});\n`);
