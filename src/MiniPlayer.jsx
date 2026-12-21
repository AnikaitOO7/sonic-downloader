import React, { memo, useEffect, useState } from 'react';
import './MiniPlayer.css';

function command(action) {
  window.sonicAndroidDownloads?.controlPlayback?.(action);
}

// Native playback events drive the controls. No recurring WebView timer.
export function usePlayback() {
  const [track, setTrack] = useState(null);
  useEffect(() => {
    const receive = event => setTrack(event.detail?.id ? event.detail : null);
    const refresh = () => { if (!document.hidden) command('sync'); };
    window.addEventListener('sonic-playback', receive);
    document.addEventListener('visibilitychange', refresh);
    refresh();
    return () => {
      window.removeEventListener('sonic-playback', receive);
      document.removeEventListener('visibilitychange', refresh);
    };
  }, []);
  return track;
}

function Skip({ previous, enabled }) {
  return <button type="button" disabled={!enabled} aria-label={previous ? 'Previous track' : 'Next track'}
    onClick={() => command(previous ? 'previous' : 'next')}>
    <svg aria-hidden="true" width="21" height="21" viewBox="0 0 24 24" fill="currentColor">
      <path transform={previous ? 'translate(24 0) scale(-1 1)' : undefined} d="M5 4v16l12-8zM18 4h2v16h-2z"/>
    </svg>
  </button>;
}

function MiniPlayer() {
  const track = usePlayback();
  if (!track) return null;
  const { title, state, index, count, position, duration, speed } = track;
  const playing = state === 'Playing';
  const pause = playing || state === 'Loading';
  const progress = duration > 0 ? Math.max(0, Math.min(1, position / duration)) : 0;
  const remaining = Math.max(0, (duration - position) / (speed || 1));
  return <aside className="mini-player" aria-label="Now playing" data-playing={playing}>
    <button type="button" className="mini-track" aria-label={'Open player for ' + title} onClick={() => command('open')}>
      <span className="mini-disc" aria-hidden="true" />
      <span className="mini-info">
        <small>{state}{count > 1 ? ' · ' + (index + 1) + '/' + count : ''}</small>
        <strong>{title}</strong>
      </span>
    </button>
    {count > 1 && <Skip previous enabled={track.previous} />}
    <button type="button" className="mini-toggle" aria-label={pause ? 'Pause music' : 'Play music'} onClick={() => command('toggle')}>
      <svg aria-hidden="true" width="21" height="21" viewBox="0 0 24 24" fill="currentColor">
        <path d={pause ? 'M5 4h5v16H5zM14 4h5v16h-5z' : 'M6 3v18l15-9z'} />
      </svg>
    </button>
    {count > 1 && <Skip enabled={track.next} />}
    <button type="button" aria-label="Stop music" onClick={() => command('stop')}>
      <svg aria-hidden="true" width="18" height="18" viewBox="0 0 24 24" fill="currentColor"><rect x="4" y="4" width="16" height="16" rx="3"/></svg>
    </button>
    {duration > 0 && <span className="mini-progress" aria-hidden="true">
      <span key={[track.id, position, duration, speed, state].join('/')}
        style={{ transform: 'scaleX(' + progress + ')', animationDuration: remaining + 'ms' }} />
    </span>}
  </aside>;
}

export default memo(MiniPlayer);
