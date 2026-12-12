const { test } = require('node:test');
const assert = require('node:assert/strict');
const { probe, diagnostics } = require('./diagnostics');
test('probe returns only availability and numeric version', async () => {
  assert.deepEqual(await probe('tool', [], (_c,_a,_o,cb) => cb(null, 'ffmpeg version 7.1.2 private/path')), {available:true,version:'7.1.2'});
  assert.deepEqual(await probe('tool', [], (_c,_a,_o,cb) => cb(new Error('secret'), 'private 1.2')), {available:false,version:null});
});
test('report contains only allowlisted fields', async () => {
  const report = await diagnostics('python', (_c,_a,_o,cb) => cb(null, '2026.12.1 secret'));
  assert.deepEqual(Object.keys(report), ['schema','node','ytDlp','ffmpeg']);
  assert.ok(!JSON.stringify(report).includes('secret'));
});
