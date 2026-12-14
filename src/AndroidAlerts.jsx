import React, { useLayoutEffect, useState } from 'react';

export default function AndroidAlerts({ ready, completion, onCompletion }) {
  const bridge = window.sonicAndroidDownloads;
  const [settings, setSettings] = useState(null);
  const [error, setError] = useState('');

  function refresh() {
    try { setSettings(JSON.parse(bridge.notificationSettings())); }
    catch { setError('Could not read Android notification settings.'); }
  }

  // Populate the switches before the updater scrolls into view on a cold launch.
  useLayoutEffect(() => {
    if (!ready) return;
    refresh();
    const timer = window.setTimeout(() => bridge.promptForAlertsOnce?.(), 400);
    window.addEventListener('focus', refresh);
    window.addEventListener('sonic-alert-permission', refresh);
    document.addEventListener('visibilitychange', refresh);
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener('focus', refresh);
      window.removeEventListener('sonic-alert-permission', refresh);
      document.removeEventListener('visibilitychange', refresh);
    };
  }, [ready]);

  function change(option, enabled) {
    setError('');
    if (!bridge.setNotificationOption(option, enabled)) setError('Could not save this option. Please try again.');
    refresh();
  }

  return <section className="phone-alerts" aria-label="Android notifications">
    <span className="panel-kicker">NOTIFICATIONS</span>
    {settings && <>
      <label><span>Download progress<small>Music, videos, queue items and app updates</small></span>
        <input type="checkbox" checked={settings.progress} onChange={event => change('progress', event.target.checked)} /></label>
      <label><span>Media completion<small>Saved videos, music and queue results</small></span>
        <input type="checkbox" checked={completion} onChange={event => onCompletion(event.target.checked)} /></label>
      <label><span>New SONIC releases<small>Check every 6 hours when online. Android may delay checks.</small></span>
        <input type="checkbox" checked={settings.updates} onChange={event => change('updates', event.target.checked)} /></label>
      <small>{settings.allowed ? 'Manage direct file and torrent notifications in Android.' : 'Android notifications are off. Allow them to see progress and updates.'}</small>
      <button type="button" className="text-button" onClick={() => bridge.openNotificationSettings()}>ANDROID NOTIFICATION SETTINGS ↗</button>
    </>}
    {error && <small className="queue-error" role="status">{error}</small>}
  </section>;
}
