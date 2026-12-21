import React, { memo, useEffect, useMemo, useRef, useState } from 'react';
import { readStorage, writeStorage } from './downloads/workspace.js';
import Playlists from './Playlists.jsx';
import { usePlayback } from './MiniPlayer.jsx';

const favoritesKey = 'sonic.library.favorites.v1';
const pageSize = 30;
const categories = ['All', 'Favorites', 'Audio', 'Video', 'Other'];
let nextRequest = 0;

function fileType(name) {
  // MediaStore can append a duplicate number after the extension.
  name = name.replace(/ \(\d+\)$/, '');
  if (/\.(mp3|m4a|opus|ogg|oga|wav|aac|flac)$/i.test(name)) return 'Audio';
  if (/\.(mp4|m4v|mov|webm|mkv|3gp)$/i.test(name)) return 'Video';
  return 'Other';
}

function AndroidLibrary({ formatBytes, history, playlistsOpen = false, onShowPlaylists }) {
  const bridge = window.sonicAndroidDownloads;
  const playback = usePlayback();
  const [files, setFiles] = useState([]);
  const [favorites, setFavorites] = useState(() => {
    const saved = readStorage(favoritesKey, []);
    return new Set(Array.isArray(saved) ? saved : []);
  });
  const [category, setCategory] = useState('All');
  const [query, setQuery] = useState('');
  const [sort, setSort] = useState('newest');
  const [limit, setLimit] = useState(pageSize);
  const [confirmId, setConfirmId] = useState(null);
  const [status, setStatus] = useState('');
  const [loading, setLoading] = useState(true);
  const request = useRef(0);

  const refresh = () => {
    if (document.hidden) return;
    request.current = ++nextRequest;
    setLoading(true);
    setStatus('');
    try { bridge.refreshLibrary(request.current); }
    catch {
      setLoading(false);
      setStatus('Could not read Downloads/Sonic. Tap Refresh to try again.');
    }
  };

  useEffect(() => {
    function receive({ detail }) {
      if (detail?.requestId !== request.current) return;
      setLoading(false);
      if (!Array.isArray(detail.files)) {
        setStatus('Could not read Downloads/Sonic. Tap Refresh to try again.');
        return;
      }
      setFiles(detail.files.map(file => ({ ...file, type: fileType(file.filename) })));
    }
    window.addEventListener('sonic-library', receive);
    document.addEventListener('visibilitychange', refresh);
    refresh();
    return () => {
      window.removeEventListener('sonic-library', receive);
      document.removeEventListener('visibilitychange', refresh);
    };
  }, [history]);

  const matches = useMemo(() => {
    const term = query.trim().toLowerCase();
    const filtered = files.filter(file =>
      (category === 'All' || category === file.type || (category === 'Favorites' && favorites.has(file.id))) &&
      file.filename.toLowerCase().includes(term));
    if (sort === 'name') filtered.sort((a, b) => a.filename.localeCompare(b.filename, undefined, { sensitivity: 'base' }));
    if (sort === 'size') filtered.sort((a, b) => b.size - a.size);
    return filtered;
  }, [files, category, favorites, query, sort]);

  const tracks = useMemo(() => matches.filter(file => file.type === 'Audio').map(file => file.id), [matches]);

  function playQueue(shuffle, ids = tracks) {
    setStatus('');
    try {
      if (!bridge.playAudioQueue(JSON.stringify(ids), shuffle)) throw new Error();
    } catch { setStatus('Could not open this queue. Refresh your library and try again.'); }
  }

  function updateView(setValue, value) {
    setValue(value);
    setLimit(pageSize);
    setConfirmId(null);
    setStatus('');
  }

  function toggleFavorite(id) {
    const next = new Set(favorites);
    if (next.has(id)) next.delete(id);
    else next.add(id);
    setFavorites(next);
    if (!writeStorage(favoritesKey, [...next])) setStatus('Favorites could only be saved for this session.');
  }

  function remove(file) {
    setConfirmId(null);
    try {
      const result = JSON.parse(bridge.deleteSavedDownload(file.id));
      if (result.cancelled) throw new Error();
      request.current = 0;
      setFiles(current => current.filter(item => item.id !== file.id));
      setStatus('Deleted ' + file.filename);
      if (favorites.has(file.id)) toggleFavorite(file.id);
    } catch { setStatus('Could not delete the file. Refresh and try again.'); }
  }

  function canQueue(file) {
    return file.type === 'Audio' && playback && playback.id !== file.id &&
      !['Finished', 'Error'].includes(playback.state) && typeof bridge.playNext === 'function';
  }

  function launch(file, share) {
    setStatus('');
    try {
      if (!share && file.id === playback?.id) return bridge.controlPlayback('open');
      const opened = share ? bridge.shareSavedDownload(file.id)
        : file.type === 'Other' ? bridge.openSavedDownload(file.id) : bridge.playSavedDownload(file.id);
      if (!opened) throw new Error();
    } catch { setStatus('Could not ' + (share ? 'share' : 'open') + ' this file. Check that it is still available.'); }
  }

  return <section className="phone-library" aria-label="Saved on this phone">
    {playlistsOpen && status && <p className="file-summary" role="status">{status}</p>}
    {!playlistsOpen && <>
    <div className="workspace-heading">
      <div><span className="panel-kicker">DOWNLOADS / SONIC</span><h3>Saved on this phone</h3></div>
      <button className="text-button" type="button" onClick={refresh} disabled={loading}>{loading ? 'READING…' : 'REFRESH'}</button>
    </div>
    <div className="desktop-library-controls">
      <input type="search" aria-label="Search saved files" placeholder="Search files" value={query} onChange={event => updateView(setQuery, event.target.value)} />
      <select aria-label="Sort saved files" value={sort} onChange={event => updateView(setSort, event.target.value)}>
        <option value="newest">Newest first</option>
        <option value="name">Name A–Z</option>
        <option value="size">Largest first</option>
      </select>
    </div>
    <div className="file-filters" role="group" aria-label="Filter saved files">
      {categories.map(name => <button key={name} type="button" aria-pressed={category === name}
        onClick={() => updateView(setCategory, name)}>{name}</button>)}
    </div>
    <p role="status" className="file-summary">{status || (loading ? 'Reading saved files…' :
      matches.length ? matches.length + (matches.length === 1 ? ' file' : ' files') + ' · ' + formatBytes(matches.reduce((sum, file) => sum + file.size, 0))
        : query.trim() ? 'No matching files. Try another search.' : category === 'Favorites' ? 'Tap the star on a file to keep it here.' : 'No files in this view yet.')}</p>
    {tracks.length > 1 && typeof bridge?.playAudioQueue === 'function' &&
      <div className="library-playback" role="group" aria-label="Play matching audio">
        <button type="button" disabled={loading} onClick={() => playQueue(false)}>
          <span aria-hidden="true">▶</span> Play all · {tracks.length}
        </button>
        <button type="button" disabled={loading} onClick={() => playQueue(true)}>
          <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor"
            strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M3 6h2c6 0 7 12 13 12h3m-3-3 3 3-3 3M3 18h2c2 0 3-1 5-3m4-6c1-2 2-3 4-3h3m-3-3 3 3-3 3" />
          </svg> Shuffle
        </button>
      </div>}
    </>}
    {onShowPlaylists && <Playlists active={playlistsOpen} files={files} tracks={tracks}
      onShow={() => { setStatus(''); onShowPlaylists(); }} onPlay={playQueue} loading={loading} />}
    {!playlistsOpen && matches.slice(0, limit).map(file => (
      <article key={file.id} className="phone-file">
        <div className="phone-file-info">
          <span className="file-mark" data-kind={file.type} aria-hidden="true">{{ Audio: '♫', Video: '▶', Other: '▤' }[file.type]}</span>
          <div><strong>{file.filename}</strong><small>{file.type} · {formatBytes(file.size)} · {new Date(file.savedAt).toLocaleDateString()}</small></div>
          <button type="button" className="file-star" aria-label={'Favorite ' + file.filename} aria-pressed={favorites.has(file.id)}
            onClick={() => toggleFavorite(file.id)}>{favorites.has(file.id) ? '★' : '☆'}</button>
        </div>
        {confirmId === file.id ? <div className="file-actions">
          <span>Delete from phone?</span>
          <button type="button" className="text-button" onClick={() => setConfirmId(null)}>KEEP</button>
          <button type="button" className="text-button queue-error" disabled={loading} onClick={() => remove(file)}>DELETE FILE</button>
        </div> : <div className={'file-actions' + (canQueue(file) ? ' audio-actions' : '')}>
          <button type="button" className="text-button play-media-button" onClick={() => launch(file, false)}>{file.type === 'Other' ? 'OPEN FILE' : file.id === playback?.id ? 'OPEN PLAYER' : 'PLAY IN SONIC'}</button>
          {canQueue(file) && <button type="button" className="text-button play-media-button"
            onClick={() => { if (!bridge.playNext(file.id)) setStatus('Could not queue this song. Refresh your library.'); }}>PLAY NEXT</button>}
          <button type="button" className="text-button" onClick={() => launch(file, true)}>SHARE</button>
          <button type="button" className="text-button queue-error" onClick={() => setConfirmId(file.id)}>DELETE</button>
        </div>}
      </article>
    ))}
    {!playlistsOpen && matches.length > limit && <button className="text-button" type="button" onClick={() => setLimit(limit + pageSize)}>SHOW MORE · {matches.length - limit} LEFT</button>}
  </section>;
}

export default memo(AndroidLibrary);
