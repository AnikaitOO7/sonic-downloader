import { describe, it, expect } from 'vitest';
import { normalizeMagnet } from './torrent.js';
describe('torrent input',()=>{
 it('accepts a canonical info hash',()=>expect(normalizeMagnet('magnet:?xt=urn:btih:'+'a'.repeat(40))).toBe('magnet:?xt=urn:btih:'+'a'.repeat(40)));
 it('rejects invalid hashes and ambiguous inputs',()=>{for(const value of ['https://example.com','magnet:?xt=urn:btih:abc','magnet:?xt=urn:btih:'+'a'.repeat(40)+'&xt=urn:btih:'+'b'.repeat(40)])expect(()=>normalizeMagnet(value)).toThrow();});
});