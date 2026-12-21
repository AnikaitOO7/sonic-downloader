import React, { useState } from 'react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import AndroidLibrary from './AndroidLibrary.jsx';

const show = HTMLDialogElement.prototype.showModal;
let files;
const history = [];

function Library({ initial = false }) {
  const [active, setActive] = useState(initial);
  return <AndroidLibrary history={history} formatBytes={String} playlistsOpen={active}
    onShowPlaylists={() => setActive(true)} />;
}

beforeEach(() => {
  files = ['Blue.wav', 'Rain.wav', 'Dawn.mp3', 'Clip.mp4'].map((filename, i) => ({
    filename, id: String(i), savedAt: 0, size: 1024,
  }));
  HTMLDialogElement.prototype.showModal = function () { this.open = true; };
  window.sonicAndroidDownloads = {
    refreshLibrary: requestId => window.dispatchEvent(new CustomEvent('sonic-library', { detail: { requestId, files } })),
    playAudioQueue: vi.fn(() => true),
    deleteSavedDownload: vi.fn(),
  };
});

afterEach(() => {
  cleanup();
  localStorage.clear();
  vi.restoreAllMocks();
  delete window.sonicAndroidDownloads;
  if (show) HTMLDialogElement.prototype.showModal = show;
  else delete HTMLDialogElement.prototype.showModal;
});

const click = name => fireEvent.click(screen.getByRole('button', { name }));
const change = (label, value) => fireEvent.change(screen.getByLabelText(label), { target: { value } });

it('saves filtered audio, restores the order, and deletes only the playlist', () => {
  render(<Library />);
  change('Search saved files', '.wav');
  click(/Save as playlist · 2/);
  change('Playlist name', '  Weekend  ');
  click('Move up Rain.wav');
  click('Save playlist');
  expect(screen.getByText('Weekend')).toBeVisible();
  cleanup();
  render(<Library initial />);
  click(/Play$/);
  expect(window.sonicAndroidDownloads.playAudioQueue).toHaveBeenCalledWith('["1","0"]', false);
  click('Shuffle');
  expect(window.sonicAndroidDownloads.playAudioQueue).toHaveBeenCalledWith('["1","0"]', true);
  click('Remove');
  click('Keep');
  expect(screen.getByText('Weekend')).toBeVisible();
  click('Remove');
  click('Remove playlist');
  expect(window.sonicAndroidDownloads.deleteSavedDownload).not.toHaveBeenCalled();
  cleanup();
  render(<Library initial />);
  expect(screen.queryByText('Weekend')).toBeNull();
});

it('creates and edits a list without duplicate tracks or non-audio entries', () => {
  render(<Library initial />);
  click(/New playlist/);
  expect(screen.queryByText('Clip.mp4')).toBeNull();
  change('Playlist name', 'Travel');
  change('Find songs', 'ra');
  expect(screen.queryByText('Blue.wav')).toBeNull();
  click('Rain.wav');
  click('Save playlist');
  click('Edit tracks');
  change('Playlist name', 'Trip');
  click('Pick songs');
  click('Dawn.mp3');
  click('Blue.wav');
  click('Order · 3');
  click('Remove Rain.wav');
  click('Save playlist');
  expect(screen.getByText('Trip')).toBeVisible();
  click(/Play$/);
  expect(window.sonicAndroidDownloads.playAudioQueue).toHaveBeenCalledWith('["2","0"]', false);
});

it('skips missing songs and preserves them unless explicitly removed', () => {
  render(<Library />);
  click(/Save as playlist · 3/);
  change('Playlist name', 'Morning');
  click('Save playlist');
  cleanup();
  const original = files;
  files = files.slice(2);
  render(<Library initial />);
  expect(screen.getByText('1 song · 2 unavailable')).toBeVisible();
  click(/Play$/);
  expect(window.sonicAndroidDownloads.playAudioQueue).toHaveBeenCalledWith('["2"]', false);
  cleanup();
  files = original;
  render(<Library initial />);
  expect(screen.getByText('3 songs')).toBeVisible();
});

it('keeps unsaved changes visible on storage failure and rejects duplicate names', () => {
  render(<Library />);
  click(/Save as playlist · 3/);
  change('Playlist name', 'Mix');
  vi.spyOn(Storage.prototype, 'setItem').mockImplementationOnce(() => { throw new Error('full'); });
  click('Save playlist');
  expect(screen.getByRole('alert')).toHaveTextContent('Could not save');
  click('Save playlist');
  click(/New playlist/);
  change('Playlist name', 'mix');
  click('Rain.wav');
  click('Save playlist');
  expect(screen.getByRole('alert')).toHaveTextContent('already in use');
  click('Cancel');
  expect(screen.getByText('Mix')).toBeVisible();
});
