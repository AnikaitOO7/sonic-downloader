'use strict';
function bandwidthArgs(value) {
  if (value === undefined || value === 0) return [];
  if (!Number.isSafeInteger(value) || value < 32 || value > 102400) throw new RangeError('Speed limit must be 0 or an integer from 32 to 102400 KiB/s.');
  return ['--limit-rate', String(value * 1024)];
}
module.exports = { bandwidthArgs };
