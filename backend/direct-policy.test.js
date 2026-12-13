const { test } = require('node:test');
const assert = require('node:assert/strict');
const { isPublicIPv4, validateDirectUrl, resolveDirectTarget } = require('./direct-policy.cjs');

test('rejects private, reserved and non-IPv4 addresses', () => {
  for (const address of ['127.0.0.1','10.1.2.3','169.254.169.254','172.16.0.1','192.168.1.1','100.64.0.1','192.0.2.1','198.51.100.1','203.0.113.1','224.0.0.1','::1','::ffff:127.0.0.1']) {
    assert.equal(isPublicIPv4(address), false, address);
  }
  assert.equal(isPublicIPv4('8.8.8.8'), true);
});

test('accepts HTTPS and strips fragments; rejects unsafe URL forms', () => {
  assert.equal(validateDirectUrl('https://example.com/file#part').href, 'https://example.com/file');
  for (const url of ['http://example.com','https://user:pass@example.com','https://example.com:8443','https://localhost','https://127.1','https://[::1]','file:///etc/passwd']) {
    assert.throws(() => validateDirectUrl(url));
  }
});

test('rejects mixed public and private DNS answers and empty answers', async () => {
  await assert.rejects(resolveDirectTarget('https://example.com/file', async () => [{address:'8.8.8.8'}, {address:'10.0.0.1'}]));
  await assert.rejects(resolveDirectTarget('https://example.com/file', async () => []));
  const result = await resolveDirectTarget('https://example.com/file', async () => [{address:'8.8.8.8'}]);
  assert.equal(result.address, '8.8.8.8');
  assert.equal(result.family, 4);
});
