const { test } = require('node:test');
const assert = require('node:assert/strict');
const { bandwidthArgs } = require('./bandwidth');
test('bandwidth defaults to unlimited and converts KiB to bytes', () => {
  assert.deepEqual(bandwidthArgs(undefined), []);
  assert.deepEqual(bandwidthArgs(0), []);
  assert.deepEqual(bandwidthArgs(512), ['--limit-rate', '524288']);
});
test('bandwidth rejects invalid or injected values', () => {
  for (const value of [-1, 31, 102401, 32.5, '512', null, {}, '--exec']) assert.throws(() => bandwidthArgs(value), RangeError);
});
