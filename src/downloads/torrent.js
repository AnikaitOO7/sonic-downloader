// Parse magnet input without accepting arbitrary executable arguments.
export function normalizeMagnet(value) {
  if(typeof value !== 'string'||value.length>8192) throw Error('Invalid magnet link');
  const url=new URL(value.trim());
  if(url.protocol!=='magnet:'||url.host||url.pathname||url.hash) throw Error('Invalid magnet link');
  const hashes=url.searchParams.getAll('xt');
  if(hashes.length!==1||!/^urn:btih:(?:[a-f0-9]{40}|[a-z2-7]{32})$/i.test(hashes[0])) throw Error('A single BitTorrent v1 info hash is required');
  return 'magnet:?xt='+hashes[0].toLowerCase();
}
