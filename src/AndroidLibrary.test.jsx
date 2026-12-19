import React from 'react';
import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import AndroidLibrary from './AndroidLibrary.jsx';

afterEach(() => {
  cleanup();
  localStorage.clear();
  delete window.sonicAndroidDownloads;
});

it('plays MediaStore duplicates without treating extra extensions as media', () => {
  const files = ['song.wav (1)', 'song.wav.exe (2)'].map((filename, id) => ({
    filename, id: String(id), savedAt: 0, size: 100,
  }));
  const playSavedDownload = vi.fn(() => true);
  window.sonicAndroidDownloads = {
    refreshLibrary: requestId => window.dispatchEvent(new CustomEvent('sonic-library', {
      detail: { requestId, files },
    })),
    playSavedDownload,
  };
  render(<AndroidLibrary formatBytes={String} history={[]} />);
  fireEvent.click(screen.getByText('Audio'));
  expect(screen.queryByText('song.wav.exe (2)')).toBeNull();
  fireEvent.click(screen.getByText('PLAY IN SONIC'));
  expect(playSavedDownload).toHaveBeenCalledWith('0');
});

function openLibrary(names) {
  const files = names.map((filename, id) => ({ filename, id: String(id), savedAt: 0, size: 12 }));
  const playAudioQueue = vi.fn(() => true);
  window.sonicAndroidDownloads = {
    refreshLibrary: requestId => window.dispatchEvent(new CustomEvent('sonic-library', {
      detail: { requestId, files },
    })),
    playAudioQueue,
  };
  render(<AndroidLibrary formatBytes={String} history={[]} />);
  return playAudioQueue;
}

it('queues the entire search in sort order, excluding videos and non-audio files', () => {
  const play = openLibrary(['Mix B.wav', 'Mix A.mp3 (1)', 'Mix A.mp4', 'Mix B.zip', 'Unrelated.mp3']);
  fireEvent.change(screen.getByLabelText('Search saved files'), { target: { value: 'mix' } });
  fireEvent.change(screen.getByLabelText('Sort saved files'), { target: { value: 'name' } });
  fireEvent.click(screen.getByRole('button', { name: /Play all · 2/ }));
  expect(play).toHaveBeenCalledWith('["1","0"]', false);
  fireEvent.click(screen.getByText('Video'));
  expect(screen.queryByText('Shuffle')).toBeNull();
});

it('shuffles only favorite audio and reports launch errors', () => {
  const play = openLibrary(['A.mp3', 'B.mp3', 'C.mp3', 'D.mp4']);
  for (const name of ['A.mp3', 'C.mp3', 'D.mp4']) fireEvent.click(screen.getByLabelText('Favorite ' + name));
  fireEvent.click(screen.getByText('Favorites'));
  play.mockReturnValueOnce(false);
  fireEvent.click(screen.getByText('Shuffle'));
  expect(play).toHaveBeenCalledWith('["0","2"]', true);
  expect(screen.getByText(/Could not open this queue/)).toBeVisible();
});

it('plays matching tracks beyond the first page', () => {
  const names = Array.from({ length: 34 }, (_, index) => index + '.flac');
  const play = openLibrary(names);
  expect(screen.queryByText('33.flac')).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: /Play all · 34/ }));
  expect(JSON.parse(play.mock.calls[0][0])).toEqual(names.map((_, index) => String(index)));
});
