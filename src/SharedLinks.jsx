import React, { useEffect, useRef, useState } from 'react';

const videoSites = /^(?:(?:www\.|m\.|music\.)?youtube\.com|youtu\.be|(?:www\.|m\.)?instagram\.com|(?:www\.|story\.)?snapchat\.com|(?:www\.|m\.|vm\.|vt\.)?tiktok\.com|(?:www\.|mobile\.)?(?:x|twitter)\.com|t\.co|(?:www\.|m\.)?pinterest\.com|pin\.it)$/;
const destinations = { music: 'Music', video: 'Video', manager: 'Download Manager', torrent: 'Torrent Manager' };

function parseShare(text) {
  const links = new Map();
  for (const match of text.matchAll(/(?:https?:\/\/|magnet:\?)[^\s<>"\u0000-\u001f]+/gi)) {
    const raw = match[0].replace(/[.,!…]+$/, '').replace(/\)$/, value => match[0].includes('(') ? value : '');
    if (raw.length > 8192) continue;
    try {
      const url = new URL(raw);
      if (url.username || url.password) continue;
      const host = url.hostname.replace(/\.$/, '');
      const magnet = url.protocol === 'magnet:';
      if (magnet ? !url.searchParams.has('xt') : !host) continue;
      const kind = magnet || /\.torrent$/i.test(url.pathname) ? 'torrent'
        : /^(?:(?:on|www|m)\.)?soundcloud\.com$/.test(host) ? 'music'
        : videoSites.test(host) ? 'video' : 'manager';
      links.set(raw, { raw, kind, title: magnet ? url.searchParams.get('dn') || 'Magnet link' : host });
      if (links.size === 40) break;
    } catch { /* Skip malformed text from the sending app. */ }
  }
  return [...links.values()];
}

export default function SharedLinks({ mediaBusy, hasSource, hasTorrent, onUse }) {
  const [links, setLinks] = useState(null);
  const [pasted, setPasted] = useState(false);
  const dialog = useRef(null);
  useEffect(() => {
    function paste() {
      let text = '';
      try { text = window.sonicAndroidDownloads.readClipboard() || ''; } catch { /* Clipboard unavailable. */ }
      setPasted(true);
      setLinks(parseShare(text));
    }
    function receive() {
      const text = window.sonicAndroidDownloads.takeSharedText?.();
      if (!text) return;
      setPasted(false);
      const incoming = parseShare(text);
      setLinks(current => current ? [...current, ...incoming.filter(link => !current.some(other => other.raw === link.raw))].slice(0, 40) : incoming);
    }
    window.addEventListener('sonic-share', receive);
    window.addEventListener('sonic-paste', paste);
    receive();
    return () => {
      window.removeEventListener('sonic-share', receive);
      window.removeEventListener('sonic-paste', paste);
    };
  }, []);
  useEffect(() => {
    if (links && !dialog.current.open) dialog.current.showModal();
  }, [links]);

  if (!links) return null;
  function useLink(link, action) {
    onUse(link.raw, link.kind, action);
    setLinks(links.length === 1 ? null : links.filter(item => item !== link));
  }
  return <dialog ref={dialog} className="shared-links" aria-labelledby="share-title" onCancel={() => setLinks(null)}>
    <div className="workspace-heading">
      <div><span className="panel-kicker">{pasted ? 'CLIPBOARD' : 'SHARED WITH SONIC'}</span><h2 id="share-title">{links.length > 1 ? 'Review links' : 'Review link'}</h2></div>
      <button type="button" className="text-button" onClick={() => setLinks(null)}>DISMISS</button>
    </div>
    {!links.length && <p>{pasted ? 'No usable links found. Copy a web address or magnet link and try again.' : 'Share a web address or magnet link to get started.'}</p>}
    {links.map(link => {
      const media = link.kind === 'video' || link.kind === 'music';
      const replace = media ? hasSource : link.kind === 'torrent' && hasTorrent;
      return <article key={link.raw}>
        <strong>{link.title}</strong>
        <p>{link.raw}</p>
        <div className="file-actions">
          <button type="button" className="text-button play-media-button" disabled={media && mediaBusy}
            onClick={() => useLink(link, 'open')}>{replace ? 'Replace link in ' : 'Open in '}{destinations[link.kind]}</button>
          {media && <button type="button" className="text-button" onClick={() => useLink(link, 'queue')}>ADD TO QUEUE</button>}
        </div>
        {media && mediaBusy && <small>Source in use. You can still add this link to the queue.</small>}
      </article>;
    })}
  </dialog>;
}
