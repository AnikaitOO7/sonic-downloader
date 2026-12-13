const http = require('node:http');
const https = require('node:https');
const dns = require('node:dns/promises');
const net = require('node:net');
const fs = require('node:fs');
const path = require('node:path');
const { randomUUID } = require('node:crypto');
const { Transform } = require('node:stream');
const { pipeline } = require('node:stream/promises');
const { setTimeout: delay } = require('node:timers/promises');
const MAX_BYTES = 2 * 1024 ** 3;
function publicIPv4(ip) {
  if (net.isIP(ip) !== 4) return false;
  const [a,b,c] = ip.split('.').map(Number);
  return !(a===0 || a===10 || a===127 || a>=224 || (a===100&&b>=64&&b<=127) || (a===169&&b===254) || (a===172&&b>=16&&b<=31) || (a===192&&(b===168||b===0||b===88)) || (a===198&&(b===18||b===19||(b===51&&c===100))) || (a===203&&b===0&&c===113));
}
function validateUrl(value) {
  if(typeof value !== 'string'||value.length>2048) throw Error('Invalid URL');
  const url=new URL(value);
  if(!['http:','https:'].includes(url.protocol)||url.username||url.password||url.port||url.hostname.startsWith('[')||net.isIP(url.hostname)) throw Error('Unsupported URL');
  return url;
}
async function requestPublic(value,signal,redirects=0) {
  const url=validateUrl(value);
  const addresses=await dns.lookup(url.hostname,{family:4,all:true});
  if(!addresses.length||addresses.some(x=>!publicIPv4(x.address))) throw Error('Non-public destination');
  const ip=addresses[0].address;
  const response=await new Promise((resolve,reject)=>{
    const req=(url.protocol==='https:'?https:http).get(url,{signal,agent:false,family:4,autoSelectFamily:false,lookup:(_host,options,cb)=>options.all?cb(null,[{address:ip,family:4}]):cb(null,ip,4)},resolve);
    req.on('error',reject);req.setTimeout(30000,()=>req.destroy(Error('Network timeout')));
  });
  if([301,302,303,307,308].includes(response.statusCode)){
    response.destroy();
    if(redirects>=5||!response.headers.location) throw Error('Redirect limit');
    const next=new URL(response.headers.location,url);
    if(url.protocol==='https:'&&next.protocol!=='https:') throw Error('Insecure redirect');
    return requestPublic(next.href,signal,redirects+1);
  }
  if(response.statusCode!==200){response.destroy();throw Error('Remote request failed');}
  return {response,url};
}
async function downloadDirect(value,dir,signal,progress,rate=0){
  const {response,url}=await requestPublic(value,signal);
  const total=Number(response.headers['content-length'])||0;
  if(total>MAX_BYTES){response.destroy();throw Error('File exceeds size limit');}
  const name=(path.posix.basename(url.pathname).replace(/[^a-zA-Z0-9._-]/g,'_').replace(/^\.+/,'').slice(-100)||'download.bin');
  const target=path.join(dir,randomUUID()+'-'+name);
  let bytes=0,last=0;const start=Date.now();
  try{
    await fs.promises.mkdir(dir,{recursive:true});
    const meter=new Transform({transform(chunk,_enc,cb){
      bytes+=chunk.length;
      if(bytes>MAX_BYTES)return cb(Error('File exceeds size limit'));
      const now=Date.now();
      if(now-last>250){last=now;progress({percent:total?Math.min(99,bytes/total*100):0,stage:bytes+' bytes received'});}
      const wait=rate?Math.max(0,bytes/(rate*1024)*1000-(now-start)):0;
      delay(wait,undefined,{signal}).then(()=>cb(null,chunk),cb);
    }});
    await pipeline(response,meter,fs.createWriteStream(target,{flags:'wx'}),{signal});
    if(total&&bytes!==total)throw Error('Incomplete file');
    return target;
  }catch(error){response.destroy();await fs.promises.unlink(target).catch(()=>{});throw error;}
}
module.exports={publicIPv4,validateUrl,downloadDirect};
