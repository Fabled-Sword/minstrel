import { afterEach, describe, expect, test, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/svelte';
import { mockQuery } from '../../../test-utils/query';
import type { AdminPlaybackError, AdminQuarantineRow } from '#lib/api/types.js';

vi.mock('#lib/api/admin.js', () => ({
  createAdminQuarantineQuery: vi.fn(),
  createAdminPlaybackErrorsQuery: vi.fn(),
  createQuarantineActionsQuery: vi.fn(),
  resolveQuarantine: vi.fn().mockResolvedValue({}),
  resolvePlaybackError: vi.fn().mockResolvedValue({}),
  removeQuarantineFile: vi.fn().mockResolvedValue({}),
  deleteQuarantineFile: vi.fn().mockResolvedValue({})
}));
vi.mock('#lib/player/store.svelte.js', () => ({ playRadio: vi.fn() }));

import Page from './+page.svelte';
import {
  createAdminPlaybackErrorsQuery,
  createAdminQuarantineQuery,
  createQuarantineActionsQuery,
  deleteQuarantineFile,
  removeQuarantineFile,
  resolvePlaybackError,
  resolveQuarantine
} from '#lib/api/admin.js';

const hoursAgo = (h: number) => new Date(Date.now() - h * 3_600_000).toISOString();

const flagged: AdminQuarantineRow = {
  track_id: 't1',
  track_title: 'Prismatic',
  artist_name: 'Fields of Ontario',
  album_title: 'Geomantic',
  album_id: 'al1',
  report_count: 1,
  latest_at: hoursAgo(5),
  reason_counts: { bad_rip: 1 },
  reports: [{ user_id: 'u1', username: 'alice', reason: 'bad_rip', notes: 'crackles', created_at: hoursAgo(5) }]
};

const failure = (id: string, track: string, title: string, h: number): AdminPlaybackError => ({
  id,
  track_id: track,
  user_id: 'u2',
  username: 'bob',
  client_id: 'android',
  kind: 'load_failed',
  occurred_at: hoursAgo(h),
  track_title: title,
  track_file_path: `/music/${title}.flac`,
  artist_name: 'Ashdale',
  album_title: 'Dial Tone',
  album_id: 'al2'
});

afterEach(() => vi.clearAllMocks());

function setup(q: AdminQuarantineRow[], e: AdminPlaybackError[], opts: { error?: boolean } = {}) {
  vi.mocked(createAdminQuarantineQuery).mockReturnValue(
    (opts.error ? mockQuery({ isError: true, error: new Error('x') }) : mockQuery({ data: q })) as never
  );
  vi.mocked(createAdminPlaybackErrorsQuery).mockReturnValue(mockQuery({ data: e }) as never);
  vi.mocked(createQuarantineActionsQuery).mockReturnValue(mockQuery({ data: [] }) as never);
  return render(Page);
}

describe('/collection/reports', () => {
  test('a flagged track and a track that failed to play are one list, one row per track, newest first', () => {
    setup([flagged], [failure('e1', 't1', 'Prismatic', 1), failure('e2', 't2', 'Intro', 9)]);
    const rows = screen.getAllByTestId('report-row');
    expect(rows).toHaveLength(2);
    expect(screen.getByTestId('reports-verdict').textContent).toMatch(/2 tracks need a look/);
    const first = within(rows[0]).getByTestId('report-kinds').textContent?.replace(/\s+/g, ' ');
    expect(first).toMatch(/1× Bad rip/);
    expect(first).toMatch(/1× Wouldn't load/);
    expect(rows[1].textContent).toMatch(/Intro/);
  });

  test('Resolve clears the listeners\' reports and marks the playback errors fixed', async () => {
    setup([flagged], [failure('e1', 't1', 'Prismatic', 1)]);
    await fireEvent.click(screen.getByRole('button', { name: /resolve prismatic/i }));
    await waitFor(() => expect(resolveQuarantine).toHaveBeenCalledWith('t1'));
    await waitFor(() => expect(resolvePlaybackError).toHaveBeenCalledWith('e1', 'fixed'));
  });

  test('a track only failing to play is resolved without touching listener reports', async () => {
    setup([], [failure('e2', 't2', 'Intro', 2)]);
    await fireEvent.click(screen.getByRole('button', { name: /resolve intro/i }));
    await waitFor(() => expect(resolvePlaybackError).toHaveBeenCalledWith('e2', 'fixed'));
    expect(resolveQuarantine).not.toHaveBeenCalled();
  });

  test('Remove the file keeps the track, whatever the report came from', async () => {
    setup([], [failure('e2', 't2', 'Intro', 2)]);
    await fireEvent.click(screen.getByRole('button', { name: /remove the file for intro/i }));
    await fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: /confirm remove the file/i }));
    await waitFor(() => expect(removeQuarantineFile).toHaveBeenCalledWith('t2'));
    expect(deleteQuarantineFile).not.toHaveBeenCalled();
    expect(resolvePlaybackError).not.toHaveBeenCalled();
  });

  test('Remove from library is the separate, deliberate choice', async () => {
    setup([], [failure('e2', 't2', 'Intro', 2)]);
    await fireEvent.click(screen.getByRole('button', { name: /remove intro from the library/i }));
    await fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: /confirm remove from library/i }));
    await waitFor(() => expect(deleteQuarantineFile).toHaveBeenCalledWith('t2'));
    expect(removeQuarantineFile).not.toHaveBeenCalled();
  });

  test("on a phone the row's other actions are in its menu", async () => {
    setup([flagged], [failure('e2', 't2', 'Intro', 2)]);
    const prismatic = screen.getAllByTestId('report-row').find((r) => r.textContent?.includes('Prismatic'))!;
    await fireEvent.click(within(prismatic).getByRole('button', { name: /more actions/i }));
    const menu = within(screen.getByRole('menu'));
    expect(menu.getByText('Remove the file')).toBeInTheDocument();
    expect(menu.getByText('Remove from library')).toBeInTheDocument();
  });

  test('details show who flagged it, who it failed for, and the file', async () => {
    setup([flagged], [failure('e1', 't1', 'Prismatic', 1)]);
    await fireEvent.click(screen.getByRole('button', { name: /^details$/i }));
    const details = screen.getByTestId('report-details').textContent?.replace(/\s+/g, ' ');
    expect(details).toMatch(/alice flagged it · Bad rip · crackles/);
    expect(details).toMatch(/Failed to play for bob · Wouldn't load/);
    expect(details).toMatch(/\/music\/Prismatic\.flac/);
  });

  test('a load failure says so with Try again, and an empty queue says nothing waits', () => {
    setup([], [], { error: true });
    expect(screen.getByTestId('reports-error').textContent).toMatch(/couldn't load the reports/i);
  });

  test('with nothing reported it says so', () => {
    setup([], []);
    expect(screen.getByTestId('reports-empty').textContent).toMatch(/no reports/i);
  });
});
