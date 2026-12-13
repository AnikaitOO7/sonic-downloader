import React from 'react';
import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import AndroidHome, { Appearance, loadAppearance, prioritize, requeueFailed } from './AndroidHome.jsx';

afterEach(() => {
  cleanup();
  delete window.sonicAndroidDownloads;
  localStorage.removeItem('sonic.appearance.v1');
});

it('prioritizes waiting links without moving the active item or mutating the queue', () => {
  const queue = ['downloading', 'queued', 'failed', 'queued'].map((status, id) => ({ status, id }));
  expect(prioritize(queue, 3).map(item => item.id)).toEqual([0, 3, 1, 2]);
  expect(prioritize(queue, 0)).toBe(queue);
  expect(prioritize(queue, 2)).toBe(queue);
  expect(queue[1].id).toBe(1);
});

it('resets stale progress for failed downloads only', () => {
  const queue = ['failed', 'cancelled', 'completed', 'queued'].map(status => ({ status, progress: 91, error: 'old' }));
  const next = requeueFailed(queue);
  expect(next[0]).toMatchObject({ status: 'queued', progress: 0, error: '' });
  expect(next.slice(1)).toEqual(queue.slice(1));
});

it('routes active media, queue, and idle states without misreading zero progress', () => {
  const navigate = vi.fn();
  const props = { navigate, queue: [{ status: 'downloading', progress: 57 }] };
  const { rerender } = render(<AndroidHome {...props} progress={0} />);
  fireEvent.click(screen.getByText('View progress · 0%'));
  expect(navigate).toHaveBeenLastCalledWith('progress');
  rerender(<AndroidHome {...props} />);
  fireEvent.click(screen.getByText('View progress · 57%'));
  expect(navigate).toHaveBeenLastCalledWith('queue');
  rerender(<AndroidHome navigate={navigate} queue={[]} />);
  fireEvent.click(screen.getByText('New download'));
  expect(navigate).toHaveBeenLastCalledWith('source');
  expect(screen.queryByRole('meter')).toBeNull();
});

it('refreshes available space when returning to the app', () => {
  let free = 30;
  window.sonicAndroidDownloads = { getStorageSpace: () => JSON.stringify({ free, total: 100 }) };
  render(<AndroidHome queue={[]} formatBytes={String} />);
  expect(screen.getByRole('meter')).toHaveAttribute('aria-valuenow', '70');
  free = 25;
  fireEvent(document, new Event('visibilitychange'));
  expect(screen.getByText('25 free')).toBeInTheDocument();
});

it('persists palette and motion choices and rejects invalid stored values', () => {
  localStorage.setItem('sonic.appearance.v1', '{"glow":"unknown","still":"false"}');
  expect(loadAppearance()).toEqual({ glow: 'Pulse', still: false });
  const { rerender } = render(<Appearance value={loadAppearance()} onChange={vi.fn()} />);
  fireEvent.click(screen.getByText('Dusk'));
  rerender(<Appearance value={loadAppearance()} onChange={vi.fn()} />);
  fireEvent.click(screen.getByLabelText('Reduce motion'));
  expect(loadAppearance()).toEqual({ glow: 'Dusk', still: true });
});
