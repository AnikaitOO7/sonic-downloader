import React from 'react';
import './DirectTransfers.css';

function speed(bytes) {
  if (bytes < 1024) return Math.round(bytes) + ' B/s';
  if (bytes < 1024 ** 2) return (bytes / 1024).toFixed(1) + ' KiB/s';
  return (bytes / 1024 ** 2).toFixed(1) + ' MiB/s';
}

function remaining(seconds) {
  const value = Math.ceil(seconds);
  if (value < 60) return value + 's left';
  if (value < 3600) return Math.floor(value / 60) + 'm ' + value % 60 + 's left';
  return Math.floor(value / 3600) + 'h ' + Math.floor(value % 3600 / 60) + 'm left';
}

export function TransferOverview({ tasks, onPause }) {
  const running = tasks.filter(task => task.status === 'downloading');
  const queued = tasks.filter(task => task.status === 'queued').length;
  const paused = tasks.filter(task => task.status === 'paused').length;
  const rate = running.reduce((sum, task) => sum + (task.bytesPerSecond || 0), 0);
  if (!running.length && !queued && !paused) return null;
  return <section className="direct-overview" aria-label="All direct transfers">
    <div className="direct-counts"><strong>↓ {speed(rate)}</strong><span>DIRECT FILES</span></div>
    <div className="direct-counts"><span>{running.length} active</span><span>{queued} queued</span><span>{paused} paused</span></div>
    <div className="direct-group-actions">
      {(running.length > 0 || queued > 0) && <button type="button" onClick={() => onPause(true)}>Ⅱ Pause all</button>}
      {paused > 0 && <button type="button" onClick={() => onPause(false)}>▶ Resume all</button>}
    </div>
  </section>;
}

export function TransferProgress({ task }) {
  const { status, filename, total, bytes, bytesPerSecond: rate, canResume } = task;
  const paused = status === 'paused';
  const waiting = status === 'queued' && task.retryAt > 0;
  if (status !== 'downloading' && !paused && !waiting) return null;
  const percent = total > 0 ? Math.min(100, Math.floor(bytes * 100 / total)) : undefined;
  let detail = total > 0 ? 'Estimating time' : 'Size unknown';
  if (rate > 0 && total > bytes) detail = remaining((total - bytes) / rate);
  if (percent === 100) detail = 'Saving file';
  if (paused) detail = bytes > 0 ? (canResume ? 'Partial file kept' : 'Restarts on resume') : 'Waiting to resume';
  if (waiting) detail = task.retrySeconds > 0 ? 'In ' + task.retrySeconds + 's' : 'Waiting for a slot';
  const label = waiting ? `Retry ${task.retries} of ${task.retryLimit}` :
    paused ? 'Paused' : rate > 0 ? speed(rate) : 'Waiting for data';
  const scanning = percent === undefined && status === 'downloading';
  return <div className="direct-progress">
    <div className="direct-counts">
      <strong>{label}</strong>
      <span>{detail}</span>
      {percent !== undefined && <b>{percent}%</b>}
    </div>
    <div className={'managed-download-progress' + (scanning ? ' direct-unknown' : '')}
      role="progressbar" aria-label={'Download progress for ' + filename}
      aria-valuemin={0} aria-valuemax={100} aria-valuenow={percent}>
      <span style={{ width: (percent ?? (scanning ? 35 : 0)) + '%' }} />
    </div>
  </div>;
}
