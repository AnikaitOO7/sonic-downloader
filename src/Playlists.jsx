import React, { useEffect, useMemo, useRef, useState } from 'react';
import { readStorage, writeStorage } from './downloads/workspace.js';
import './Playlists.css';

const storageKey = 'sonic.library.playlists.v1';
const page = 30;

function readPlaylists() {
  const saved = readStorage(storageKey, []);
  if (!Array.isArray(saved)) return [];
  return saved.filter(item => typeof item?.name === 'string' && item.name.trim() &&
    Array.isArray(item.ids) && item.ids.every(id => typeof id === 'string'))
    .map(item => ({ name: item.name, ids: [...new Set(item.ids)] }));
}

function PlaylistEditor({ draft, songs, onSave, onClose }) {
  const dialog = useRef(null);
  const [name, setName] = useState(draft.name);
  const [ids, setIds] = useState(draft.ids);
  const [adding, setAdding] = useState(!draft.ids.length);
  const [query, setQuery] = useState('');
  const [error, setError] = useState('');
  const [limit, setLimit] = useState(page);
  const selected = useMemo(() => new Set(ids), [ids]);
  const choices = useMemo(() => {
    const term = query.trim().toLowerCase();
    return [...songs.keys()].filter(id => songs.get(id).toLowerCase().includes(term));
  }, [songs, query]);
  const rows = adding ? choices : ids;

  useEffect(() => {
    const node = dialog.current;
    if (!node.open) node.showModal();
  }, []);

  function toggle(id) {
    setIds(selected.has(id) ? ids.filter(item => item !== id) : [...ids, id]);
  }

  function move(index, delta) {
    const next = [...ids];
    next.splice(index + delta, 0, ...next.splice(index, 1));
    setIds(next);
  }

  return <dialog className="playlist-editor" aria-labelledby="playlist-heading" ref={dialog} onClose={onClose}>
    <div className="playlist-body">
      <h3 id="playlist-heading">{draft.name ? 'Edit playlist' : 'New playlist'}</h3>
      <input aria-label="Playlist name" placeholder="Playlist name" maxLength={60}
        value={name} onChange={event => { setName(event.target.value); setError(''); }} />
      <div className="playlist-switch">
        <button type="button" aria-pressed={!adding} onClick={() => { setAdding(false); setLimit(page); }}>Order · {ids.length}</button>
        <button type="button" aria-pressed={adding} onClick={() => { setAdding(true); setLimit(page); }}>Pick songs</button>
      </div>
      {adding && <input type="search" aria-label="Find songs" placeholder="Find songs"
        value={query} onChange={event => { setQuery(event.target.value); setLimit(page); }} />}
      <div key={String(adding)} className="playlist-songs">
        {!rows.length && <p>{adding ? 'No matching songs.' : 'Use Pick songs to add audio.'}</p>}
        {rows.slice(0, limit).map((id, index) => {
          const title = songs.get(id) || 'Unavailable track';
          if (adding) return <button type="button" key={id} aria-pressed={selected.has(id)} onClick={() => toggle(id)}>
            <span aria-hidden="true">{selected.has(id) ? '✓' : '+'}</span>{title}
          </button>;
          return <div key={id} className="playlist-track">
            <span>{index + 1}. {title}</span>
            <button type="button" aria-label={'Move up ' + title} disabled={!index} onClick={() => move(index, -1)}>↑</button>
            <button type="button" aria-label={'Move down ' + title} disabled={index === ids.length - 1}
              onClick={() => { move(index, 1); if (index + 1 === limit) setLimit(limit + page); }}>↓</button>
            <button type="button" aria-label={'Remove ' + title} onClick={() => toggle(id)}>×</button>
          </div>;
        })}
        {rows.length > limit && <button type="button" onClick={() => setLimit(limit + page)}>Show more · {rows.length - limit} left</button>}
      </div>
      {error && <p role="alert">{error}</p>}
      <div className="playlist-switch">
        <button type="button" onClick={onClose}>Cancel</button>
        <button type="button" className="playlist-primary" disabled={!ids.length || !name.trim()}
          onClick={() => setError(onSave({ name: name.trim(), ids }) || '')}>Save playlist</button>
      </div>
    </div>
  </dialog>;
}

export default function Playlists({ active, files, tracks, onShow, onPlay, loading }) {
  const [lists, setLists] = useState(readPlaylists);
  const [draft, setDraft] = useState(null);
  const [deleting, setDeleting] = useState(null);
  const [message, setMessage] = useState('');
  const songs = useMemo(() => new Map(files.filter(file => file.type === 'Audio')
    .map(file => [file.id, file.filename])), [files]);

  function edit(list) {
    setDeleting(null);
    setMessage('');
    setDraft(list);
  }

  function save(list) {
    if (lists.some(item => item !== draft && item.name.toLowerCase() === list.name.toLowerCase())) {
      return 'That playlist name is already in use.';
    }
    const next = draft.name ? lists.map(item => item === draft ? list : item) : [list, ...lists];
    if (!writeStorage(storageKey, next)) return 'Could not save this playlist. Check available storage.';
    setLists(next);
    setDraft(null);
    onShow();
  }

  function remove(list) {
    const next = lists.filter(item => item !== list);
    if (!writeStorage(storageKey, next)) return setMessage('Could not remove the playlist.');
    setLists(next);
    setMessage('Playlist removed. Your files are still on this phone.');
    setDeleting(null);
  }

  return <>
    {active ? <div className="saved-playlists">
      <div className="workspace-heading">
        <h3>Playlists</h3>
        <button type="button" disabled={loading || !songs.size} onClick={() => edit({ name:'', ids:[] })}>+ New playlist</button>
      </div>
      {message && <p role="status">{message}</p>}
      {!lists.length && !loading && <p>{songs.size ? 'Pick songs here or save a search from Files.' : 'Download audio to create your first playlist.'}</p>}
      {lists.map(list => {
        const ready = list.ids.filter(id => songs.has(id));
        const missing = list.ids.length - ready.length;
        return <article key={list.name}>
          <div className="playlist-heading">
            <span aria-hidden="true">♫</span>
            <div><strong>{list.name}</strong>
              <small>{loading ? 'Checking files…' : ready.length + (ready.length === 1 ? ' song' : ' songs') +
                (missing ? ' · ' + missing + ' unavailable' : '')}</small>
            </div>
          </div>
          {deleting === list ? <>
            <p>Remove this playlist? Your audio files will stay on the phone.</p>
            <div className="playlist-switch">
              <button type="button" onClick={() => setDeleting(null)}>Keep</button>
              <button type="button" onClick={() => remove(list)}>Remove playlist</button>
            </div>
          </> : <>
            <div className="playlist-switch">
              <button type="button" className="playlist-primary" disabled={loading || !ready.length}
                onClick={() => onPlay(false, ready)}>▶ Play</button>
              <button type="button" disabled={loading || ready.length < 2} onClick={() => onPlay(true, ready)}>Shuffle</button>
            </div>
            <div className="playlist-edit-actions">
              <button type="button" disabled={loading} onClick={() => edit(list)}>Edit tracks</button>
              <button type="button" onClick={() => setDeleting(list)}>Remove</button>
            </div>
          </>}
        </article>;
      })}
    </div> : tracks.length > 0 && <button type="button" className="playlist-save" disabled={loading}
      onClick={() => edit({ name:'', ids:tracks })}>+ Save as playlist · {tracks.length}</button>}
    {draft && <PlaylistEditor draft={draft} songs={songs} onSave={save} onClose={() => setDraft(null)} />}
  </>;
}
