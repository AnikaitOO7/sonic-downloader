import React from 'react';
import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { reviewFirst, TorrentControls, TorrentFiles, TorrentStats } from './TorrentTools.jsx';

afterEach(cleanup);

it('keeps pending file choices visible above older transfers in their original order', () => {
  const tasks = Object.freeze([
    { id: 1, status: 'completed' }, { id: 2, status: 'queued' },
    { id: 3, status: 'selecting' }, { id: 4, status: 'downloading' },
    { id: 5, status: 'queued', review: true }, { id: 6, status: 'cancelled', review: true },
  ]);
  expect(reviewFirst(tasks).map(task => task.id)).toEqual([3, 5, 1, 2, 4, 6]);
});

it('keeps the normal add path and passes review, ordering and per-torrent limits on request', () => {
  const add = vi.fn();
  render(<TorrentControls source="https://example.org/a.torrent" onAdd={add} />);
  fireEvent.click(screen.getByText('ADD TORRENT'));
  expect(add).toHaveBeenCalledWith(false, false, 0, 0);
  fireEvent.click(screen.getByLabelText('Choose files'));
  fireEvent.click(screen.getByLabelText('Sequential'));
  fireEvent.click(screen.getByText('Speed limits'));
  fireEvent.change(screen.getByLabelText('Download (KiB/s)'), { target: { value: '800' } });
  fireEvent.change(screen.getByLabelText('Upload (KiB/s)'), { target: { value: '128' } });
  fireEvent.click(screen.getByText('REVIEW FILES'));
  expect(add).toHaveBeenLastCalledWith(true, true, 800, 128);
});

it('preserves actual file indices through filtering and requires an explicit selection', () => {
  const files = Array.from({ length: 8 }, (_, i) => ({ index: i * 2, path: 'Sample/' + i, size: 1024 }));
  const bridge = { torrentFiles: vi.fn(() => JSON.stringify(files)) };
  const submit = vi.fn();
  render(<TorrentFiles task={{ id: 'a' }} bridge={bridge} onStart={submit} />);
  const button = screen.getByText('DOWNLOAD SELECTED');
  expect(button).toBeDisabled();
  fireEvent.click(screen.getByText('Sample/1'));
  fireEvent.change(screen.getByLabelText('Filter files'), { target: { value: 'sample/6' } });
  fireEvent.click(screen.getByText('SELECT MATCHES'));
  expect(screen.getByText('2 of 8 selected · 2 KiB')).toBeVisible();
  fireEvent.click(button);
  expect(submit).toHaveBeenCalledWith('a', [2, 12]);
  fireEvent.click(screen.getByText('CLEAR'));
  expect(button).toBeDisabled();
  expect(bridge.torrentFiles).toHaveBeenCalledTimes(1);
});

it('clears live rates when paused', () => {
  const task = { status: 'downloading', live: { down: 2048, up: 0, peers: 4, seeds: 2, metadata: true, done: 1024, total: 4096 } };
  const { rerender } = render(<TorrentStats task={task} />);
  expect(screen.getByText('↓ 2 KiB/s')).toBeVisible();
  expect(screen.getByText('4 peers · 2 seeds')).toBeVisible();
  rerender(<TorrentStats task={{ ...task, status: 'paused' }} />);
  expect(screen.queryByText('↓ 2 KiB/s')).toBeNull();
});
