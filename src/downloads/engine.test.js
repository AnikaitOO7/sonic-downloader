import { describe, it, expect } from 'vitest';
import { restoreQueue } from './engine.js';
const item = { id: '1', url: 'https://example.com/video', mode: 'video', status: 'downloading' };
describe('queue recovery', () => {
  it('requeues interrupted preparation', () => expect(restoreQueue([{...item, phase:'preparing', progress:50}])[0]).toMatchObject({status:'queued',progress:0}));
  it('requires manual review after delivery or unknown legacy phase', () => {
    for (const phase of ['delivery', undefined]) expect(restoreQueue([{...item, phase}])[0].status).toBe('failed');
  });
  it('preserves completed jobs and rejects malformed storage', () => {
    expect(restoreQueue([{...item,status:'completed'},null,{}])).toEqual([{...item,status:'completed'}]);
    expect(restoreQueue(null)).toEqual([]);
  });
});
