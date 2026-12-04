import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/svelte';
import { mockQuery } from '../../../test-utils/query';
import type { ScanStatus } from '#lib/api/admin.js';

vi.mock('@tanstack/svelte-query', async (orig) => {
  const actual = (await orig()) as Record<string, unknown>;
  return { ...actual, useQueryClient: () => ({ invalidateQueries: vi.fn() }) };
});

vi.mock('#lib/api/admin.js', () => ({
  createScanStatusQuery: vi.fn(),
  createCoverageQuery: vi.fn(),
  createFingerprintCoverageQuery: vi.fn(),
  triggerScan: vi.fn().mockResolvedValue({}),
  refetchMissingCovers: vi.fn().mockResolvedValue({ started: true }),
  researchMissingArt: vi.fn().mockResolvedValue({ version: 1 }),
  // The loudness and fingerprint settings load on mount and have their own
  // suites; left pending.
  getLoudnessSettings: vi.fn(() => new Promise(() => {})),
  updateLoudnessSettings: vi.fn(),
  getLoudnessCoverage: vi.fn(() => new Promise(() => {})),
  getFingerprintSettings: vi.fn(() => new Promise(() => {})),
  updateFingerprintSettings: vi.fn(),
  getLibraryFolders: vi.fn().mockResolvedValue({
    saved: false,
    folders: [
      { path: '/music', present: true, tracks: 1200 },
      { path: '/more-music', present: true, tracks: 3 }
    ]
  }),
  updateLibraryFolders: vi.fn()
}));

import LibraryPage from './+page.svelte';
import {
  createScanStatusQuery,
  createCoverageQuery,
  createFingerprintCoverageQuery,
  triggerScan,
  researchMissingArt,
  refetchMissingCovers
} from '#lib/api/admin.js';

const hoursAgo = (h: number) => new Date(Date.now() - h * 3_600_000).toISOString();

afterEach(() => vi.clearAllMocks());

function setup(scan: Partial<ScanStatus> = { id: '', started_at: '', finished_at: null, in_flight: false }) {
  vi.mocked(createScanStatusQuery).mockReturnValue(mockQuery({ data: scan }) as never);
  vi.mocked(createCoverageQuery).mockReturnValue(
    mockQuery({ data: { total: 100, with_art: 90, pending: 6, settled: 4, pending_no_mbid: 0 } }) as never
  );
  vi.mocked(createFingerprintCoverageQuery).mockReturnValue(
    mockQuery({ data: { total: 100, fingerprinted: 80, rejected: 1, pending: 19, enabled: true } }) as never
  );
  return render(LibraryPage);
}

const squash = (el: Element) => el.textContent?.replace(/\s+/g, ' ').trim();

describe('Admin › Library', () => {
  test('lists the folders Minstrel reads', async () => {
    setup();
    const folders = [...(await screen.findByTestId('library-folders')).children].map((el) => el.textContent);
    expect(folders).toEqual(['/music', '/more-music']);
  });

  test('before any scan it says so, with no job rows', () => {
    setup();
    expect(screen.getByText("Hasn't run yet.")).toBeInTheDocument();
    expect(screen.queryAllByTestId('scan-job')).toHaveLength(0);
  });

  test('a running scan has a row per job, each with what it did and where it is', () => {
    setup({
      id: 's1',
      started_at: hoursAgo(0.1),
      finished_at: null,
      in_flight: true,
      library: { scanned: 1200, added: 3, updated: 2, skipped: 1195, errored: 0 }
    });
    const jobs = screen.getAllByTestId('scan-job').map(squash);
    expect(jobs[0]).toBe('Reading files 1,200 read · 3 new · 2 changed Processing');
    expect(jobs[1]).toMatch(/^MusicBrainz ids Pending$/);
    expect((screen.getByRole('button', { name: /scanning…/i }) as HTMLButtonElement).disabled).toBe(true);
  });

  test('a failed scan says so on the scan row', () => {
    setup({ id: 's1', started_at: hoursAgo(2), finished_at: hoursAgo(1), in_flight: false, error_message: 'library root not mounted' });
    expect(screen.getByText(/failed 1h ago: library root not mounted/i)).toBeInTheDocument();
  });

  test('Run scan starts one', async () => {
    setup();
    await fireEvent.click(screen.getByRole('button', { name: /run scan/i }));
    await waitFor(() => expect(triggerScan).toHaveBeenCalled());
    await waitFor(() => expect(screen.getByTestId('toast').textContent).toMatch(/scan started/i));
  });

  test('cover art says how many have art, and can look for the missing and look again', async () => {
    setup();
    expect(screen.getByText('90 of 100 albums have art · 6 still to look for · 4 no source has')).toBeInTheDocument();
    await fireEvent.click(screen.getByRole('button', { name: /look for missing covers/i }));
    await waitFor(() => expect(refetchMissingCovers).toHaveBeenCalled());
    await fireEvent.click(screen.getByRole('button', { name: /^look again$/i }));
    await waitFor(() => expect(researchMissingArt).toHaveBeenCalled());
  });

  test('fingerprint progress is one line', () => {
    setup();
    expect(screen.getByText('80 of 100 tracks · 19 to go · 1 unreadable')).toBeInTheDocument();
  });
});
