import React from 'react';
import { afterEach, beforeEach, expect, it } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import PatchNotes from './PatchNotes.jsx';

const { showModal, close } = HTMLDialogElement.prototype;
beforeEach(() => {
  HTMLDialogElement.prototype.showModal = function () { this.open = true; };
  HTMLDialogElement.prototype.close = function () {
    this.open = false;
    this.dispatchEvent(new Event('close'));
  };
});

afterEach(() => {
  cleanup();
  localStorage.removeItem('sonic.patchNotes.readVersion');
  Object.assign(HTMLDialogElement.prototype, { showModal, close });
});

it('opens offline notes and marks the installed release read only after opening it', () => {
  const { unmount } = render(<PatchNotes home installed="1.2.1" />);
  expect(screen.getByText('NEW')).toBeInTheDocument();
  expect(screen.queryByRole('dialog')).toBeNull();
  fireEvent.click(screen.getByRole('button'));
  expect(screen.getByText('Patch notes in SONIC')).toBeVisible();
  fireEvent.click(screen.getByRole('button', { name: 'v1.2.0' }));
  expect(screen.getByText('Playback')).toBeVisible();
  fireEvent.click(screen.getByRole('button', { name: 'Close patch notes' }));
  expect(screen.queryByRole('dialog')).toBeNull();
  unmount();
  render(<PatchNotes home installed="1.2.1" />);
  expect(screen.queryByText('NEW')).toBeNull();
});

it('previews GitHub notes as text during the download and preserves the installed notes', () => {
  const update = {
    type: 'download-progress', version: '1.3.0', releaseUrl: 'https://github.com/example',
    notes: '## SONIC Android v1.3.0\n### Improvements\n- **Fast** playback\n- [Example](https://example.com)\n<img src=x onerror=alert()>',
  };
  render(<PatchNotes installed="1.2.1" update={update} />);
  fireEvent.click(screen.getByRole('button'));
  expect(screen.getByText('Improvements')).toBeInTheDocument();
  expect(screen.getByRole('list')).toHaveTextContent('Fast playbackExample');
  expect(screen.queryByRole('link')).toBeNull();
  expect(screen.queryByRole('img')).toBeNull();
  expect(localStorage.getItem('sonic.patchNotes.readVersion')).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'v1.2.1' }));
  expect(screen.getByText('Patch notes in SONIC')).toBeVisible();
});

it('does not substitute installed notes for a release with a missing description', () => {
  render(<PatchNotes installed="1.2.1" update={{ version: '1.2.2', releaseUrl: 'https://github.com/example' }} />);
  fireEvent.click(screen.getByRole('button'));
  expect(screen.getByText(/No patch notes/)).toBeVisible();
  expect(screen.queryByText('Patch notes in SONIC')).toBeNull();
});
