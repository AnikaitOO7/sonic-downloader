import React from 'react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import SharedLinks from './SharedLinks.jsx';

const originalShow = HTMLDialogElement.prototype.showModal;

it('only reads the clipboard on request and offers destinations without starting downloads', () => {
  const onUse = vi.fn();
  window.sonicAndroidDownloads.readClipboard = vi.fn(() => 'https://youtu.be/example https://example.org/demo.zip');
  render(<SharedLinks onUse={onUse} />);
  expect(window.sonicAndroidDownloads.readClipboard).not.toHaveBeenCalled();
  act(() => window.dispatchEvent(new Event('sonic-paste')));
  expect(screen.getByText('Open in Download Manager')).toBeInTheDocument();
  expect(screen.getByText('Open in Video')).toBeInTheDocument();
  expect(onUse).not.toHaveBeenCalled();
  fireEvent.click(screen.getByText('DISMISS'));
  expect(screen.queryByRole('dialog')).toBeNull();
});
beforeEach(() => {
  HTMLDialogElement.prototype.showModal = function () { this.open = true; };
  window.sonicAndroidDownloads = { takeSharedText: vi.fn() };
});

afterEach(() => {
  cleanup();
  delete window.sonicAndroidDownloads;
  if (originalShow) HTMLDialogElement.prototype.showModal = originalShow;
  else delete HTMLDialogElement.prototype.showModal;
});

it('routes mixed shared links without starting a download or replacing a busy source', () => {
  const onUse = vi.fn();
  const track = 'https://on.soundcloud.com/example';
  const file = 'https://example.org/song.wav?name=a&v=1';
  window.sonicAndroidDownloads.takeSharedText.mockReturnValueOnce('Listen ' + track + ' ' + track + ' ' + file);
  render(<SharedLinks onUse={onUse} mediaBusy />);
  expect(screen.getByText('Open in Music')).toBeDisabled();
  expect(onUse).not.toHaveBeenCalled();
  fireEvent.click(screen.getByText('ADD TO QUEUE'));
  expect(onUse).toHaveBeenCalledWith(track, 'music', 'queue');
  fireEvent.click(screen.getByText('Open in Download Manager'));
  expect(onUse).toHaveBeenCalledWith(file, 'manager', 'open');
  expect(screen.queryByRole('dialog')).toBeNull();
});

it('reviews links arriving after launch and skips URLs with credentials', () => {
  const onUse = vi.fn();
  render(<SharedLinks onUse={onUse} />);
  const video = 'https://youtu.be/tZW-6XGyAcQ';
  const torrent = 'https://example.org/linux.torrent?mirror=2';
  window.sonicAndroidDownloads.takeSharedText.mockReturnValueOnce(video + ' https://user:pass@example.org/ ' + torrent);
  act(() => window.dispatchEvent(new Event('sonic-share')));
  fireEvent.click(screen.getByText('Open in Video'));
  expect(onUse).toHaveBeenCalledWith(video, 'video', 'open');
  fireEvent.click(screen.getByText('Open in Torrent Manager'));
  expect(onUse).toHaveBeenCalledWith(torrent, 'torrent', 'open');
  expect(screen.queryByRole('dialog')).toBeNull();
});
