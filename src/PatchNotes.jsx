import React, { useEffect, useRef, useState } from 'react';
import { readStorage, writeStorage } from './downloads/workspace.js';
import './PatchNotes.css';

const seenKey = 'sonic.patchNotes.readVersion';
const bundled = import.meta.glob('../android/patch-notes/*.md', { eager: true, query: '?raw', import: 'default' });
const versions = Object.keys(bundled).map(path => path.split('/').pop().slice(0, -3));
const compare = (a, b) => a.localeCompare(b, 'en', { numeric: true });

function inline(text) {
  // GitHub release text stays inert. Do not load remote HTML, links or images.
  return text.replace(/!?\[([^\]]+)\]\([^)]+\)/g, '$1').split(/(\*\*[^*]+\*\*|`[^`]+`)/g).map((part, i) => {
    if (i % 2 === 0) return part;
    return part.startsWith('**')
      ? <strong key={i}>{part.slice(2, -2)}</strong>
      : <code key={i}>{part.slice(1, -1)}</code>;
  });
}

function NotesBody({ text }) {
  const blocks = [];
  let list = [];
  function flush() {
    if (!list.length) return;
    blocks.push(<ul key={blocks.length}>{list}</ul>);
    list = [];
  }
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim();
    if (!line || /^#{1,6}\s+SONIC Android v\d+\.\d+\.\d+$/i.test(line)) continue;
    if (/^[-*+]\s/.test(line)) {
      list.push(<li key={list.length}>{inline(line.slice(2))}</li>);
      continue;
    }
    flush();
    blocks.push(/^#{1,6}\s/.test(line)
      ? <h3 key={blocks.length}>{inline(line.replace(/^#+\s+/, ''))}</h3>
      : <p key={blocks.length}>{inline(line)}</p>);
  }
  flush();
  return blocks.length ? blocks : <p>No patch notes were published for this version.</p>;
}

export default function PatchNotes({ installed, update, home = false }) {
  const dialog = useRef(null);
  const [selected, setSelected] = useState(null);
  const [read, setRead] = useState(() => readStorage(seenKey, '') === installed);
  const available = update?.releaseUrl && update.version !== installed ? update.version : null;
  const target = available || installed;
  const current = selected || target;
  const choices = [available, installed, ...versions.filter(v => compare(v, installed) < 0).sort(compare).reverse()].filter(Boolean);
  const notes = available && current === available ? update.notes : bundled['../android/patch-notes/' + current + '.md'];

  useEffect(() => {
    if (!selected) return;
    if (!dialog.current.open) dialog.current.showModal();
    if (selected === installed) {
      writeStorage(seenKey, installed);
      setRead(true);
    }
  }, [selected, installed]);

  return <>
    <button className={'patch-trigger' + (home ? ' patch-trigger--home' : '')} type="button"
      aria-haspopup="dialog" onClick={() => setSelected(target)}>
      <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinejoin="round" aria-hidden="true">
        <path d="M10 3 12.5 10 20 12.5 12.5 15 10 22 7.5 15 1 12.5 7.5 10Z M19 1v7m-3.5-3.5h7" />
      </svg>
      <span>{home ? 'What’s new' : 'Patch notes'} · v{target}</span>
      {home && !read && <small>NEW</small>}
      <span aria-hidden="true">›</span>
    </button>
    {selected && <dialog ref={dialog} className="patch-notes" aria-labelledby="patch-title"
      onClose={() => setSelected(null)} onClick={event => {
        if (event.target === dialog.current) dialog.current.close();
      }}>
      <div className="patch-layout">
        <div className="patch-titlebar">
          <div><small>SONIC / {current === installed ? 'INSTALLED' : current === available ? 'AVAILABLE' : 'PREVIOUS'}</small>
            <h2 id="patch-title">Patch notes</h2>
          </div>
          <button type="button" aria-label="Close patch notes" onClick={() => dialog.current.close()}>×</button>
        </div>
        <div className="patch-versions" role="group" aria-label="Release version">
          {choices.map(version => <button key={version} type="button" aria-pressed={version === current}
            onClick={() => setSelected(version)}>v{version}</button>)}
        </div>
        <div key={current} className="patch-content" tabIndex={0} role="region" aria-label={'Changes in v' + current}>
          <NotesBody text={notes || ''} />
        </div>
      </div>
    </dialog>}
  </>;
}
