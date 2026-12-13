import { expect, it } from 'vitest';
import { planDirectLinks } from './directLinks.js';

it('separates past downloads and skips active transfers, fragments and duplicates', () => {
  const links = ['https://a.com/1', 'https://a.com/1#again', 'https://a.com/2', 'https://a.com/3'];
  const tasks = [{ url: links[2], status: 'completed' }, { url: links[3], status: 'paused' }];
  expect(planDirectLinks(links.join('\n'), tasks)).toEqual({
    fresh: [links[0]], previous: [links[2]], skipped: 2, invalid: [],
  });
});

it('preserves query strings and ports and retains invalid input for correction', () => {
  const good = ['http://127.0.0.1:8080/a?token=1', 'http://127.0.0.1:8080/a?token=2'];
  const bad = ['ftp://files.test/a', 'https://user:pass@files.test/a', 'not a URL'];
  expect(planDirectLinks([...good, ...bad].join('\r\n'), [])).toEqual({
    fresh: good, previous: [], skipped: 0, invalid: bad,
  });
});

it('lets active entries take precedence over completed ones and permits new attempts after failure', () => {
  const url = 'https://files.test/a';
  const tasks = ['failed', 'cancelled'].map(status => ({ status, url }));
  expect(planDirectLinks(url, tasks).fresh).toEqual([url]);
  const active = ['completed', 'scheduled'].map(status => ({ status, url }));
  expect(planDirectLinks(url, active)).toEqual({ fresh: [], previous: [], skipped: 1, invalid: [] });
});
