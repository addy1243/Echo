import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import sources, { devices } from '../firebase/functions/sources.mjs';
import { parse } from '../firebase/functions/protocol.mjs';

// Run after :core:test and node generate.mjs. Never read installed app data.
const generated = path => readFileSync(new URL('../../core/build/' + path, import.meta.url), 'utf8');

test('client and relay agree on source allowlist', () => {
  const names = generated('generated/diagnostics/echo-sources.txt').split('\n');
  assert.deepEqual(new Set(names.map(name => name.replace(/\.kt$/, ''))), sources);
});

test('relay includes exactly the client device catalog', () => {
  assert.deepEqual([...devices].sort(), generated('diagnostics-contract/devices.txt').split('\n'));
});

for (const platform of ['android', 'windows']) {
  test(`${platform} Kotlin HTTP body satisfies relay schema`, () => {
    const report = parse(generated(`diagnostics-contract/${platform}.txt`));
    assert.equal(report.signature, `${platform} PLAYBACK IOException`);
    assert.match(report.example, /Code: 2004  HTTP: 403.*SCREEN_OFF,OFFLINE,ERROR/s);
    if (platform === 'android') assert.match(report.example, /Device: GOOGLE PIXEL_8  RAM: 4_TO_8_GIB  Battery optimization: EXEMPT/);
    else assert.doesNotMatch(report.example, /Device:/);
  });
}
