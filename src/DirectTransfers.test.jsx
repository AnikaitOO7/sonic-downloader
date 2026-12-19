import React from 'react';
import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { TransferOverview, TransferProgress } from './DirectTransfers.jsx';

afterEach(cleanup);

it('keeps partial progress during backoff and clears the countdown on pause', () => {
  const task = { filename:'test.zip', status:'queued', bytes:256, total:1024, retryAt:10000,
    retries:1, retryLimit:3, retrySeconds:5 };
  const { rerender } = render(<TransferProgress task={task} />);
  expect(screen.getByText('Retry 1 of 3')).toBeVisible();
  expect(screen.getByText('In 5s')).toBeVisible();
  expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuenow','25');
  rerender(<TransferProgress task={{...task, retrySeconds:0}} />);
  expect(screen.getByText('Waiting for a slot')).toBeVisible();
  rerender(<TransferProgress task={{...task, status:'paused'}} />);
  expect(screen.queryByText(/Retry/)).toBeNull();
  expect(screen.getByText('Paused')).toBeVisible();
});

it('shows aggregate speed and scopes bulk actions to active, queued and paused items', () => {
  const change = vi.fn();
  const tasks = [{status:'downloading',bytesPerSecond:1024}, {status:'downloading',bytesPerSecond:2048},
    {status:'queued'}, {status:'paused',bytesPerSecond:256}, {status:'scheduled'}, {status:'failed'}];
  render(<TransferOverview tasks={tasks} onPause={change} />);
  expect(screen.getByText('↓ 3.0 KiB/s')).toBeVisible();
  expect(screen.getByText('2 active')).toBeVisible();
  expect(screen.getByText('1 queued')).toBeVisible();
  fireEvent.click(screen.getByText(/Pause all/));
  fireEvent.click(screen.getByText(/Resume all/));
  expect(change.mock.calls).toEqual([[true], [false]]);
});

it('hides bulk controls when only scheduled or finished tasks remain', () => {
  render(<TransferOverview tasks={[{status:'scheduled'}, {status:'completed'}]} />);
  expect(screen.queryByRole('button')).toBeNull();
});

it('shows an estimate only for an active transfer with a known size', () => {
  const task = { filename:'test.zip', status:'downloading', bytes:1024, total:8192, bytesPerSecond:1024 };
  const { rerender } = render(<TransferProgress task={task} />);
  expect(screen.getByText('7s left')).toBeVisible();
  expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuenow','12');
  rerender(<TransferProgress task={{...task, total:-1}} />);
  expect(screen.queryByText('7s left')).toBeNull();
  expect(screen.getByRole('progressbar')).not.toHaveAttribute('aria-valuenow');
  rerender(<TransferProgress task={{...task, status:'paused'}} />);
  expect(screen.getByText('Restarts on resume')).toBeVisible();
  expect(screen.queryByText(/KiB/)).toBeNull();
  rerender(<TransferProgress task={{...task, status:'failed'}} />);
  expect(screen.queryByRole('progressbar')).toBeNull();
});
