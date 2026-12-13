import React from 'react';
import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import AndroidLibrary from './AndroidLibrary.jsx';

afterEach(() => {
  cleanup();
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
