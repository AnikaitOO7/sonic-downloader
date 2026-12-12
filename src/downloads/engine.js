import { MAX_QUEUE_ITEMS } from './workspace.js';

// A delivery may have completed outside React before the app was closed.
// Never automatically repeat a potentially completed file handoff.
export function restoreQueue(stored) {
  if (!Array.isArray(stored)) return [];
  return stored.filter(item => item && typeof item.id === 'string' && typeof item.url === 'string' && ['video', 'music'].includes(item.mode))
    .filter(item => ['queued', 'downloading', 'failed', 'cancelled', 'completed'].includes(item.status))
    .slice(0, MAX_QUEUE_ITEMS)
    .map(item => {
      if (item.status !== 'downloading') return item;
      if (item.phase === 'preparing') return { ...item, status: 'queued', progress: 0, stage: '', error: 'Previous session ended before file delivery.' };
      return { ...item, status: 'failed', error: 'Delivery status unknown. Check your saved files before retrying.' };
    });
}
