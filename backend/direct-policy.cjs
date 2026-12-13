const net = require('node:net');

// Deliberately IPv4-only until IPv6 routing and address classification are supported.
function isPublicIPv4(address) {
  if (net.isIP(address) !== 4) return false;
  const [a,b,c] = address.split('.').map(Number);
  return !(a === 0 || a === 10 || a === 127 || a >= 224 ||
    (a === 100 && b >= 64 && b <= 127) ||
    (a === 169 && b === 254) || (a === 172 && b >= 16 && b <= 31) ||
    (a === 192 && (b === 168 || b === 0 || (b === 88 && c === 99))) ||
    (a === 198 && (b === 18 || b === 19 || (b === 51 && c === 100))) ||
    (a === 203 && b === 0 && c === 113));
}

function validateDirectUrl(raw) {
  if (typeof raw !== 'string' || raw.length > 2048) throw new Error('Invalid URL');
  const url = new URL(raw);
  if (url.protocol !== 'https:' || url.username || url.password || url.port ||
      url.hostname.startsWith('[') || url.hostname.endsWith('.') ||
      !url.hostname.includes('.') ||
      (net.isIP(url.hostname) && !isPublicIPv4(url.hostname))) {
    throw new Error('Unsupported direct download URL');
  }
  url.hash = '';
  return url;
}

// The transport must connect to the returned address, not resolve the host again.
// Apply this policy independently to every redirect before opening a connection.
async function resolveDirectTarget(raw, lookup) {
  const url = validateDirectUrl(raw);
  const addresses = await lookup(url.hostname, { all: true, family: 4 });
  if (!Array.isArray(addresses) || !addresses.length ||
      addresses.some(entry => !isPublicIPv4(entry.address))) {
    throw new Error('Unsafe or unavailable download address');
  }
  return { url, address: addresses[0].address, family: 4 };
}

module.exports = { isPublicIPv4, validateDirectUrl, resolveDirectTarget };
