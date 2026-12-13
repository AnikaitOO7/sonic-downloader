import React, { useEffect, useState } from 'react';
import { readStorage, writeStorage } from './downloads/workspace.js';

const key = 'sonic.appearance.v1';
const palettes = ['Pulse', 'Dusk', 'Mint'];

export function loadAppearance() {
  const saved = readStorage(key, null);
  return { glow: palettes.includes(saved?.glow) ? saved.glow : palettes[0], still: saved?.still === true };
}

export function Appearance({ value, onChange }) {
  const [unsaved, setUnsaved] = useState(false);
  function change(patch) {
    const next = { ...value, ...patch };
    setUnsaved(!writeStorage(key, next));
    onChange(next);
  }
  return <section className="phone-alerts appearance" aria-label="Appearance">
    <strong>Appearance</strong>
    <div className="palettes" role="group" aria-label="Glow color">
      {palettes.map(glow => <button key={glow} type="button" data-glow={glow}
        aria-pressed={glow === value.glow} onClick={() => change({ glow })}>
        <span />{glow}
      </button>)}
    </div>
    <label>Reduce motion<input type="checkbox" checked={value.still}
      onChange={event => change({ still: event.target.checked })} /></label>
    <small>Keep the glow and turn off interface animations. Android’s reduced motion setting also applies.</small>
    {unsaved && <small role="status">Changes apply until you close SONIC. Couldn’t save preferences.</small>}
  </section>;
}

export function prioritize(queue, id) {
  const first = queue.findIndex(item => item.status === 'queued');
  const index = queue.findIndex(item => item.status === 'queued' && item.id === id);
  if (index <= first) return queue;
  const next = queue.slice();
  next.splice(first, 0, ...next.splice(index, 1));
  return next;
}

export function requeueFailed(queue) {
  return queue.map(item => item.status === 'failed'
    ? { ...item, status: 'queued', error: '', progress: 0, stage: '' }
    : item);
}

const icons = {
  source: 'M12 3v12m-5-5 5 5 5-5M4 15v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4',
  queue: 'M3 5h17M3 11h11M3 17h7M19 11v10m-4-4 4 4 4-4',
  downloads: 'M4 4h3v16H4zM11 4v16M15 5l4-1 3 15-4 1z',
  manager: 'M3 18V6a2 2 0 0 1 2-2h5l3 3h6a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM3 10h18',
  torrent: 'M7 16l4-9m2 0 4 9M8 18h8M9 5a3 3 0 1 0 6 0 3 3 0 1 0-6 0M2 18a3 3 0 1 0 6 0 3 3 0 1 0-6 0m14 0a3 3 0 1 0 6 0 3 3 0 1 0-6 0',
  settings: 'M4 7h3m5 0h8M4 17h9m5 0h2M7 7a2.5 2.5 0 1 0 5 0 2.5 2.5 0 1 0-5 0m6 10a2.5 2.5 0 1 0 5 0 2.5 2.5 0 1 0-5 0',
  paste: 'M9 5H6a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-3M9 3h6v4H9zM8 12h8m-8 4h6',
};

function Icon({ name }) {
  return <svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor"
    strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d={icons[name]} />
  </svg>;
}

const Wave = React.memo(function Wave() {
  return <svg className="sound-wave" viewBox="0 0 400 130" preserveAspectRatio="none" aria-hidden="true">
    <defs>
      <linearGradient id="wave-ink">
        <stop stopColor="var(--ice)" /><stop offset=".5" stopColor="var(--mid)" /><stop offset="1" stopColor="var(--fire)" />
      </linearGradient>
    </defs>
    {Array.from({ length: 14 }, (_, i) =>
      <path key={i} d={`M-8 ${54+i*2} C42 ${-40+i*12} 57 ${175-i*6} 111 ${49-i*2} C155 0 181 111 222 62 S274 ${112+i*4} 314 ${87-i*3} S363 ${-43+i*11} 410 ${69+i}`}
        fill="none" stroke="url(#wave-ink)" opacity={i === 6 ? .96 : .13 + i * .014} strokeWidth={i === 6 ? 1.6 : .8} />
    )}
  </svg>;
});

function Storage({ formatBytes, progress }) {
  const [space, setSpace] = useState(null);
  const busy = progress != null;
  useEffect(() => {
    function refresh() {
      if (document.hidden) return;
      try {
        const { free, total } = JSON.parse(window.sonicAndroidDownloads.getStorageSpace());
        setSpace(total > 0 && free >= 0 && free <= total ? { free, total } : null);
      } catch { setSpace(null); }
    }
    refresh();
    document.addEventListener('visibilitychange', refresh);
    return () => document.removeEventListener('visibilitychange', refresh);
  }, [busy]);
  if (!space) return null;
  return <div className="device-space">
    <div><span>Device storage</span><strong>{formatBytes(space.free)} free</strong></div>
    <div className="space-track" role="meter" aria-label="Storage used" aria-valuemin={0} aria-valuemax={100}
      aria-valuenow={Math.round(100 * (1 - space.free / space.total))}>
      <span style={{ width: (100 * (1 - space.free / space.total)) + '%' }} />
    </div>
  </div>;
}

export default function AndroidHome({ navigate, queue, paused, progress, formatBytes }) {
  const active = queue.find(item => item.status === 'downloading');
  const waiting = queue.filter(item => item.status === 'queued').length;
  const failed = queue.filter(item => item.status === 'failed').length;
  const percent = progress ?? (active ? active.progress || 0 : null);
  const target = progress != null ? 'progress' : active ? 'queue' : 'source';
  const shortcuts = [
    ['queue', 'Queue', failed ? failed + ' failed' : paused ? 'Paused' : active ? 'Downloading' : waiting + ' waiting'],
    ['downloads', 'Library', 'Files & history'],
    ['manager', 'Direct files', 'Links & browser'],
    ['torrent', 'Torrents', 'Magnet links'],
  ];
  return <div className="phone-dashboard">
    <div className="signal-panel">
      <div className="signal-top">
        <span><i />{progress != null ? 'MEDIA DOWNLOAD' : active ? 'QUEUE ACTIVE' : 'READY'}</span>
        <button type="button" aria-label="Appearance and settings" onClick={() => navigate('settings')}><Icon name="settings" /></button>
      </div>
      <div className="signal-art" aria-hidden="true">
        <Wave />
        <div className="signal-core">
          <svg className="core-ticks" viewBox="0 0 100 100">
            <circle cx="50" cy="50" r="46" fill="none" stroke="#bacdff99" strokeWidth="3" pathLength="300" strokeDasharray=".75 4.25" />
          </svg>
          <div className="core-orbit"><i /><i /></div>
          <div className="core-disc" />
          {percent == null ? <img src="./sonic-symbol.svg" alt="" /> :
            <><svg viewBox="0 0 100 100" className="live-ring">
              <circle cx="50" cy="50" r="39" fill="none" pathLength="100" stroke="url(#wave-ink)" strokeWidth="3"
                strokeLinecap="round" strokeDasharray={percent + ' 100'} />
            </svg><b>{percent}%</b></>}
        </div>
      </div>
      <div className="signal-actions">
        <button className="signal-action" type="button" onClick={() => navigate(target)}>
          <Icon name={active && target === 'queue' ? 'queue' : 'source'} />
          {percent == null ? 'New download' : 'Progress · ' + percent + '%'}
        </button>
        <button type="button" className="paste-review" aria-label="Paste and review links"
          onClick={() => window.dispatchEvent(new Event('sonic-paste'))}><Icon name="paste" /></button>
      </div>
    </div>
    <div className="jump-grid">
      {shortcuts.map(([id, name, detail], i) => <button key={id} type="button"
        style={{ '--order': i }} onClick={() => navigate(id)}>
        <Icon name={id} /><strong>{name}</strong><small>{detail}</small>
      </button>)}
    </div>
    <Storage formatBytes={formatBytes} progress={percent} />
  </div>;
}
