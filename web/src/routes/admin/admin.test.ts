import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, cleanup } from '@testing-library/svelte';
import { mockQuery } from '../../test-utils/query';

// Mutable mock-user handle so individual tests can flip is_admin / null
// without re-importing the module under test.
const userState = vi.hoisted(() => ({
  current: null as { id: string; username: string; is_admin: boolean } | null
}));

vi.mock('#lib/auth/store.svelte.js', () => ({
  user: { get value() { return userState.current; } }
}));

vi.mock('$app/state', () => ({
  page: { url: new URL('http://localhost/admin') }
}));

vi.mock('#lib/api/admin.js', async () => {
  const { readable } = await import('svelte/store');
  return {
    createAdminSummaryQuery: vi.fn(),
    createAdminStatusQuery: vi.fn(),
    createScanStatusQuery: vi.fn(() =>
      readable({
        data: { id: '', started_at: '', finished_at: null, in_flight: false },
        isPending: false,
        isError: false
      })
    )
  };
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  userState.current = null;
});

describe('admin/+layout.ts load gate', () => {
  // The root layout signs the user in; parent() resolves once it has.
  const signedIn = { parent: async () => ({}) } as unknown as Parameters<typeof import('./+layout').load>[0];

  // Only an admin reaches an admin page; anyone else, signed in or not, is
  // sent home.
  test.each([
    ['a listener', { id: 'u1', username: 'alice', is_admin: false }, false],
    ['nobody signed in', null, false],
    ['an admin', { id: 'u1', username: 'root', is_admin: true }, true]
  ])('%s', async (_label, who, passes) => {
    userState.current = who;
    const { load } = await import('./+layout');
    if (passes) await expect(load(signedIn)).resolves.toEqual({});
    else await expect(load(signedIn)).rejects.toMatchObject({ status: 302, location: '/' });
  });

  test('opening an admin page directly waits for sign-in instead of bouncing an admin', async () => {
    userState.current = null;
    const { load } = await import('./+layout');
    const parent = async () => {
      userState.current = { id: 'u1', username: 'root', is_admin: true };
      return {};
    };
    await expect(load({ parent } as unknown as Parameters<typeof load>[0])).resolves.toEqual({});
  });
});

// Top-level imports — Svelte/Vite caches the module graph across tests,
// and dynamic re-imports inside each test produced "stale-mock" symptoms
// where the page picked up empty data despite `mockReturnValue` being set.
// Importing at module load means the mocks attach to the same handles the
// page binds against.
import { createAdminStatusQuery, createAdminSummaryQuery, createScanStatusQuery } from '#lib/api/admin.js';
import type { AdminStatus, AdminSummary } from '#lib/api/types.js';
import OverviewPage from './+page.svelte';
import AdminLayout from './+layout.svelte';
import { createRawSnippet } from 'svelte';

const DAY = 24 * 3_600_000;
const ago = (days: number) => new Date(Date.now() - days * DAY).toISOString();
const empty = { count: 0, since: null };

function summary(over: Partial<AdminSummary> = {}): AdminSummary {
  return {
    reports: empty,
    duplicates: empty,
    suspect: empty,
    missing: empty,
    ...over
  };
}

function setupOverview(data: AdminSummary | null = summary(), refetch = vi.fn(), st?: AdminStatus) {
  (createAdminSummaryQuery as ReturnType<typeof vi.fn>).mockReturnValue(
    data
      ? mockQuery({ data, refetch })
      : mockQuery({ isError: true, error: new Error('boom'), refetch })
  );
  (createAdminStatusQuery as ReturnType<typeof vi.fn>).mockReturnValue(
    st ? mockQuery({ data: st }) : mockQuery({ isPending: true })
  );
}

const minutesAgo = (m: number) => new Date(Date.now() - m * 60_000).toISOString();

function status(over: Partial<AdminStatus> = {}): AdminStatus {
  return {
    listening: { now: [], plays_day: 0, listeners_day: 0, last_play_at: null },
    library: {
      tracks: 41_000, albums: 3_200, artists: 900, bytes: 1_400_000_000_000,
      disks: [{ path: '/music', total_bytes: 4_000_000_000_000, free_bytes: 2_000_000_000_000 }]
    },
    server: {
      version: '2026.10.11.1840', channel: 'dev', started_at: minutesAgo(180), migration: 92, dirty: false,
      errors: [], error_count: 0
    },
    ...over
  };
}

// The text of a testid'd element with its whitespace folded.
const textOf = (id: string) => (screen.getByTestId(id).textContent ?? '').replace(/\s+/g, ' ').trim();

describe('admin Overview page', () => {
  test('with every queue empty, the verdict says nothing needs you, and names what is clear', () => {
    setupOverview();
    render(OverviewPage);
    expect(screen.getByTestId('verdict').textContent).toMatch(/nothing needs you/i);
    expect(screen.queryAllByTestId('needs-you')).toHaveLength(0);
    expect(screen.getByTestId('all-clear').textContent).toMatch(/no reports, duplicates, suspect sources, tracks waiting for a file/i);
  });

  test('each queue that waits on you is listed with how long its oldest has waited, and opens its page', () => {
    setupOverview(summary({
      reports: { count: 2, since: ago(3) },
      missing: { count: 1, since: ago(10) }
    }));
    render(OverviewPage);
    expect(screen.getByTestId('verdict').textContent).toMatch(/2 things need you/);
    const rows = screen.getAllByTestId('needs-you').map((r) => r.textContent?.replace(/\s+/g, ' ').trim());
    expect(rows).toEqual(['2 broken tracks reported oldest 3d ago Open', '1 track needs a file oldest 10d ago Open']);
    expect(screen.getByRole('link', { name: /2 broken tracks reported/i }).getAttribute('href')).toBe('/collection/reports');
    expect(screen.getByTestId('all-clear').textContent).not.toMatch(/reports/);
  });

  // The health queues are worked under Collection; the Overview lists
  // them, linking there.
  test('a library queue that waits on you opens its Collection page', () => {
    setupOverview(summary({ duplicates: { count: 5, since: ago(4) } }));
    render(OverviewPage);
    expect(screen.getByRole('link', { name: /5 sets of duplicates to review/i }).getAttribute('href')).toBe(
      '/collection/duplicates'
    );
  });

  test('a failed scan needs you too', async () => {
    const { readable } = await import('svelte/store');
    (createScanStatusQuery as ReturnType<typeof vi.fn>).mockReturnValueOnce(
      readable({
        data: { id: 's1', started_at: ago(1), finished_at: ago(1), in_flight: false, error_message: 'library root not mounted' },
        isPending: false,
        isError: false
      })
    );
    setupOverview();
    render(OverviewPage);
    expect(screen.getByTestId('verdict').textContent).toMatch(/1 thing needs you/);
    expect(screen.getByText(/the last library scan failed: library root not mounted/i).closest('a')?.getAttribute('href')).toBe(
      '/admin/library'
    );
  });

  test('when the queues fail to load it says so, with Try again, rather than reading as all-clear', async () => {
    const refetch = vi.fn();
    setupOverview(null, refetch);
    render(OverviewPage);
    expect(screen.queryByTestId('verdict')).toBeNull();
    expect(screen.getByTestId('summary-error').textContent).toMatch(/can't say whether anything needs you/i);
    await fireEvent.click(screen.getByRole('button', { name: /try again/i }));
    expect(refetch).toHaveBeenCalled();
  });
});

// Below the verdict, the server's state.
describe('admin Overview status', () => {
  test('who is listening, and the last day of plays', () => {
    setupOverview(summary(), vi.fn(), status({
      listening: {
        now: [{
          username: 'alex', track_id: 't1', title: 'Juin 21st', artist_name: 'Apex Sibling', album_id: 'al1',
          album_title: 'Drumkits', duration_ms: 125_000, started_at: minutesAgo(1), client: 'android', device_class: 'phone'
        }],
        plays_day: 37, listeners_day: 2, last_play_at: minutesAgo(1)
      }
    }));
    render(OverviewPage);
    const rows = screen.getAllByTestId('listening-row');
    expect(rows).toHaveLength(1);
    expect(rows[0].textContent?.replace(/\s+/g, ' ')).toMatch(/alex Juin 21st · Apex Sibling android · started 1m ago/);
    expect(textOf('listening-day')).toBe('37 plays by 2 people in the last day, the latest 1m ago.');
  });

  test('nobody listening says so', () => {
    setupOverview(summary(), vi.fn(), status());
    render(OverviewPage);
    expect(screen.getByText('Nobody is listening.')).toBeTruthy();
    expect(textOf('listening-day')).toBe('No plays in the last day.');
  });

  test('the library, its size, and the room left on its disk', () => {
    setupOverview(summary(), vi.fn(), status());
    render(OverviewPage);
    expect(textOf('library-line')).toMatch(/^41,000 tracks on 3,200 albums by 900 artists, 1.4 TB\./);
    expect(textOf('disk')).toBe('/music 2.0 TB free of 4.0 TB');
  });

  test('the server says its version, when it started, and its recent errors', () => {
    setupOverview(summary(), vi.fn(), status({
      server: {
        version: '2026.10.11.1840', channel: 'dev', started_at: minutesAgo(180), migration: 92, dirty: false, error_count: 3,
        errors: [{ at: minutesAgo(5), message: 'admin: summary', attrs: 'err=boom' }]
      }
    }));
    render(OverviewPage);
    expect(textOf('server-line')).toBe('Version 2026.10.11.1840 (dev), database schema 92, started 3h ago. 3 errors logged since; the latest 1:');
    expect(screen.getAllByTestId('server-error')[0].textContent).toMatch(/admin: summary[\s\S]*err=boom/);
  });

  test('a nearly full disk counts in the verdict', () => {
    setupOverview(summary(), vi.fn(), status({
      library: {
        tracks: 1, albums: 1, artists: 1, bytes: 1,
        disks: [{ path: '/music', total_bytes: 1_000, free_bytes: 10 }]
      }
    }));
    render(OverviewPage);
    expect(screen.getByTestId('verdict').textContent).toMatch(/1 thing needs you/);
    const needs = screen.getAllByTestId('needs-you').map((li) => li.textContent?.replace(/\s+/g, ' ').trim());
    expect(needs).toEqual(['/music is nearly full: 10 B free Open']);
  });
});

describe('admin layout', () => {
  test('the sections run down a rail', () => {
    const children = createRawSnippet(() => ({ render: () => '<p data-testid="admin-body">body</p>' }));
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    render(AdminLayout, { children } as any);
    const nav = screen.getByRole('navigation', { name: /admin sections/i });
    const links = Array.from(nav.querySelectorAll('a')).map((a) => [
      a.getAttribute('href'),
      a.textContent?.replace(/\s+/g, ' ').trim()
    ]);
    expect(links).toEqual([
      ['/admin', 'Overview'],
      ['/admin/library', 'Library'],
      ['/admin/metadata', 'Metadata sources'],
      ['/admin/email', 'Email & network'],
      ['/admin/users', 'Users'],
      ['/admin/backups', 'Backups'],
      ['/admin/diagnostics', 'Diagnostics'],
      ['/admin/tuning', 'Tuning']
    ]);
    expect(screen.getByRole('link', { name: /^overview/i })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByTestId('admin-body')).toBeInTheDocument();
  });
});
