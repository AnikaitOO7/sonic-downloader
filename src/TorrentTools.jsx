import React, { useState } from 'react';
import './TorrentTools.css';

// Keep tasks waiting for input above older transfers without reordering live progress updates.
export function reviewFirst(tasks) {
  const waiting = task => task.status === 'selecting' || (task.status === 'queued' && task.review);
  return [...tasks.filter(waiting), ...tasks.filter(task => !waiting(task))];
}

function size(value) {
  const scale = value > 0 ? Math.min(4, Math.floor(Math.log(value) / Math.log(1024))) : 0;
  return Number(((value || 0) / 1024 ** scale).toFixed(1)) + ' ' + ['B', 'KiB', 'MiB', 'GiB', 'TiB'][scale];
}

export function TorrentControls({ source, setSource, onAdd }) {
  const [review, setReview] = useState(false);
  const [sequential, setSequential] = useState(false);
  const [down, setDown] = useState('');
  const [up, setUp] = useState('');
  return <form className="torrent-tools" onSubmit={event => {
    event.preventDefault();
    if (source.trim()) onAdd(review, sequential, Number(down), Number(up));
  }}>
    <label className="workspace-label" htmlFor="torrent-source">TORRENT / MAGNET LINK</label>
    <input id="torrent-source" value={source} onChange={event => setSource(event.target.value)} placeholder="magnet:?xt=… or https://…/file.torrent" autoCapitalize="off" autoCorrect="off" maxLength={8192} />
    <div className="torrent-switches">
      <label><input type="checkbox" checked={review} onChange={event => setReview(event.target.checked)} />Choose files</label>
      <label><input type="checkbox" checked={sequential} onChange={event => setSequential(event.target.checked)} />Sequential</label>
    </div>
    <details>
      <summary>Speed limits <span>{down > 0 || up > 0 ? '↓ ' + (Number(down) || '∞') + '  ↑ ' + (Number(up) || '∞') + ' KiB/s' : 'Unlimited'}</span></summary>
      <div className="torrent-limits">
        <label>Download (KiB/s)<input type="number" inputMode="numeric" min="0" max="1000000" placeholder="Unlimited" value={down} onChange={event => setDown(event.target.value)} /></label>
        <label>Upload (KiB/s)<input type="number" inputMode="numeric" min="0" max="1000000" placeholder="Unlimited" value={up} onChange={event => setUp(event.target.value)} /></label>
      </div>
      <small>Leave blank or enter 0 for no limit. These settings apply to new torrents.</small>
    </details>
    <button className="neon-button neon-button--primary" disabled={!source.trim()}>{review ? 'REVIEW FILES' : 'ADD TORRENT'}</button>
  </form>;
}

export function TorrentStats({ task }) {
  const { live, selectedCount, sequential, down, up } = task;
  const options = [
    selectedCount && selectedCount + (selectedCount === 1 ? ' file' : ' files'),
    sequential && 'Sequential', down && '↓ ' + down + ' KiB/s limit', up && '↑ ' + up + ' KiB/s limit',
  ].filter(Boolean);
  return <>
    {options.length > 0 && <small className="torrent-options">{options.join(' · ')}</small>}
    {task.status === 'queued' && <small className="torrent-options">Fetching torrent information…</small>}
    {task.status === 'downloading' && live && <div className="torrent-stats">
      <b>↓ {size(live.down)}/s</b><b>↑ {size(live.up)}/s</b>
      <span>{live.metadata ? size(live.done) + ' / ' + size(live.total) : 'Finding metadata…'}</span>
      <span>{live.peers} peers · {live.seeds} seeds</span>
    </div>}
  </>;
}

export function TorrentFiles({ task, bridge, onStart }) {
  const [files] = useState(() => {
    try { return JSON.parse(bridge.torrentFiles(task.id)); } catch { return []; }
  });
  const [selected, setSelected] = useState(new Set());
  const [filter, setFilter] = useState('');
  const [shown, setShown] = useState(50);
  const matches = files.filter(file => file.path.toLowerCase().includes(filter.trim().toLowerCase()));
  const bytes = files.reduce((total, file) => total + (selected.has(file.index) ? file.size : 0), 0);
  function toggle(batch, enabled) {
    const next = new Set(selected);
    batch.forEach(file => enabled ? next.add(file.index) : next.delete(file.index));
    setSelected(next);
  }
  if (!files.length) return <p className="queue-error">File list unavailable. Remove this torrent and add it again.</p>;
  return <div className="torrent-tools torrent-picker">
    {files.length > 6 && <input type="search" aria-label="Filter files" placeholder="Filter files" value={filter}
      onChange={event => { setFilter(event.target.value); setShown(50); }} />}
    <div className="torrent-switches">
      <button className="text-button" type="button" onClick={() => toggle(matches, true)}>{filter ? 'SELECT MATCHES' : 'SELECT ALL'}</button>
      <button className="text-button" type="button" onClick={() => toggle(files, false)}>CLEAR</button>
    </div>
    <div className="torrent-file-list">
      {matches.slice(0, shown).map(file => <label key={file.index}>
        <input type="checkbox" checked={selected.has(file.index)} onChange={event => toggle([file], event.target.checked)} />
        <span>{file.path}</span><small>{size(file.size)}</small>
      </label>)}
      {!matches.length && <small>No matching files</small>}
      {shown < matches.length && <button className="text-button" type="button" onClick={() => setShown(shown + 50)}>SHOW MORE</button>}
    </div>
    <small>{selected.size} of {files.length} selected · {size(bytes)}</small>
    <button type="button" className="neon-button neon-button--primary" disabled={!selected.size} onClick={() => onStart(task.id, [...selected])}>DOWNLOAD SELECTED</button>
  </div>;
}
