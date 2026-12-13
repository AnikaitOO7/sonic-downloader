function normalize(value) {
  const parsed = new URL(value);
  if (!['http:', 'https:'].includes(parsed.protocol) || parsed.username || parsed.password) {
    throw new Error('Use HTTP or HTTPS links without credentials.');
  }
  parsed.hash = '';
  return parsed.href;
}

// Keep signed queries intact. Fragments never reach the download server.
export function planDirectLinks(input, tasks) {
  const active = new Set();
  const completed = new Set();
  for (const task of tasks) {
    try {
      const url = normalize(task.url);
      if (['scheduled', 'queued', 'paused', 'downloading'].includes(task.status)) active.add(url);
      if (task.status === 'completed') completed.add(url);
    } catch { /* Ignore malformed old records. */ }
  }
  const fresh = [], previous = [], invalid = [], seen = new Set();
  let skipped = 0;
  for (const line of input.split(/[\r\n]+/)) {
    const raw = line.trim();
    if (!raw) continue;
    try {
      const url = normalize(raw);
      if (seen.has(url) || active.has(url)) { skipped++; continue; }
      seen.add(url);
      (completed.has(url) ? previous : fresh).push(url);
    } catch { invalid.push(raw); }
  }
  return { fresh, previous, skipped, invalid };
}
