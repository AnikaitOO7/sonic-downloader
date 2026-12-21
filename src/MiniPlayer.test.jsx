import React from 'react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import MiniPlayer from './MiniPlayer.jsx';
import AndroidLibrary from './AndroidLibrary.jsx';

const track = { id: 'song', title: 'Neon.wav', index: 0, count: 2, position: 1000, duration: 5000,
  state: 'Playing', speed: 2, previous: false, next: true };
const emit = detail => act(() => {
  window.dispatchEvent(new CustomEvent('sonic-playback', { detail }));
});
const button = name => screen.getByRole('button', { name });

beforeEach(() => {
  window.sonicAndroidDownloads = { controlPlayback: vi.fn(), playNext: vi.fn(() => true) };
});
afterEach(() => {
  cleanup();
  delete window.sonicAndroidDownloads;
});

it('attaches to an existing session without starting playback, then clears on stop', () => {
  const { unmount } = render(<MiniPlayer />);
  const control = window.sonicAndroidDownloads.controlPlayback;
  expect(control.mock.calls).toEqual([['sync']]);
  expect(screen.queryByRole('complementary')).toBeNull();
  emit(track);
  expect(button('Previous track')).toBeDisabled();
  fireEvent.click(button('Pause music'));
  emit({ ...track, state: 'Paused' });
  fireEvent.click(button('Play music'));
  fireEvent.click(button('Next track'));
  emit({ ...track, id: 'next', index: 1, title: 'Waves.wav', next: false, previous: true });
  expect(button('Next track')).toBeDisabled();
  expect(screen.getByText('Playing · 2/2')).toBeVisible();
  fireEvent.click(button('Open player for Waves.wav'));
  fireEvent.click(button('Previous track'));
  fireEvent.click(button('Stop music'));
  emit(null);
  expect(screen.queryByRole('complementary')).toBeNull();
  unmount();
  fireEvent(document, new Event('visibilitychange'));
  expect(control.mock.calls.flat()).toEqual(['sync', 'toggle', 'toggle', 'next', 'open', 'previous', 'stop']);
});

it('hides skips for singles and refreshes on return', () => {
  render(<MiniPlayer />);
  emit({ ...track, count: 1, state: 'Finished', duration: -1 });
  expect(screen.queryByRole('button', { name: 'Next track' })).toBeNull();
  expect(button('Play music')).toBeVisible();
  fireEvent(document, new Event('visibilitychange'));
  expect(window.sonicAndroidDownloads.controlPlayback).toHaveBeenCalledTimes(2);
});

it('offers Play next only on other songs and reopens the current song without replacing its queue', () => {
  const files = [track, { id:'other', title:'Other.mp3' }, { id:'movie', title:'Movie.mp4' }]
    .map(item => ({ id:item.id, filename:item.title, size:12, savedAt:0 }));
  const bridge = window.sonicAndroidDownloads;
  bridge.refreshLibrary = requestId => window.dispatchEvent(new CustomEvent('sonic-library', { detail:{ requestId, files } }));
  render(<AndroidLibrary formatBytes={String} history={[]} />);
  expect(screen.queryByText('PLAY NEXT')).toBeNull();
  emit(track);
  fireEvent.click(button('OPEN PLAYER'));
  expect(bridge.controlPlayback).toHaveBeenLastCalledWith('open');
  fireEvent.click(button('PLAY NEXT'));
  expect(bridge.playNext).toHaveBeenCalledWith('other');
  emit({ ...track, state:'Finished' });
  expect(screen.queryByText('PLAY NEXT')).toBeNull();
});
