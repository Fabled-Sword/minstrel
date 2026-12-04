import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen } from '@testing-library/svelte';
import { createRawSnippet } from 'svelte';
import { pageUrlModule } from '#test-utils/mocks/appState.js';
import { mockQuery } from '../../test-utils/query';
import type { AdminSummary } from '#lib/api/types.js';

const state = vi.hoisted(() => ({ pageUrl: new URL('http://localhost/collection') }));
vi.mock('$app/state', () => pageUrlModule(state));
vi.mock('#lib/api/admin.js', () => ({ createAdminSummaryQuery: vi.fn() }));

import CollectionLayout from './+layout.svelte';
import CollectionPage from './+page.svelte';
import { createAdminSummaryQuery } from '#lib/api/admin.js';

const children = createRawSnippet(() => ({ render: () => `<p data-testid="tab-body">body</p>` }));

afterEach(() => vi.clearAllMocks());

const none = { count: 0, since: null };
const clear: AdminSummary = { reports: none, duplicates: none, suspect: none, missing: none };

function mockSummary(summary: AdminSummary) {
  vi.mocked(createAdminSummaryQuery).mockReturnValue(
    mockQuery({ data: summary }) as unknown as ReturnType<typeof createAdminSummaryQuery>
  );
}

function setup(path = '/collection', summary: AdminSummary = clear) {
  state.pageUrl = new URL(`http://localhost${path}`);
  mockSummary(summary);
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  return render(CollectionLayout, { children } as any);
}

describe('/collection layout', () => {
  test('the sections down the left are the overview and the health queues, the current one marked', () => {
    setup('/collection/missing');
    const nav = screen.getByRole('navigation', { name: /collection sections/i });
    const links = Array.from(nav.querySelectorAll('a')).map((a) => [a.getAttribute('href'), a.textContent?.replace(/\s+/g, ' ').trim()]);
    expect(links).toEqual([
      ['/collection', 'Overview'],
      ['/collection/reports', 'Reports'],
      ['/collection/duplicates', 'Duplicates'],
      ['/collection/suspect-sources', 'Suspect sources'],
      ['/collection/missing', 'Needs a file']
    ]);
    expect(screen.getByRole('link', { name: /needs a file/i })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByRole('link', { name: /^overview/i })).not.toHaveAttribute('aria-current');
    expect(screen.getByTestId('tab-body')).toBeTruthy();
  });

  test('the health queues carry what waits on you, and a line links to each', () => {
    setup('/collection', {
      ...clear,
      reports: { count: 2, since: null },
      duplicates: { count: 5, since: null },
      missing: { count: 9, since: null }
    });
    const nav = screen.getByRole('navigation', { name: /collection sections/i });
    const dup = Array.from(nav.querySelectorAll('a')).find((a) => a.getAttribute('href') === '/collection/duplicates')!;
    expect(dup.textContent?.replace(/\s+/g, ' ').trim()).toBe('Duplicates 5');
    const health = screen.getByTestId('collection-health');
    expect(health.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'To look at: 2 broken tracks reported, 5 sets of duplicates to review, 9 tracks need a file.'
    );
    expect(Array.from(health.querySelectorAll('a')).map((a) => a.getAttribute('href'))).toEqual([
      '/collection/reports',
      '/collection/duplicates',
      '/collection/missing'
    ]);
  });

  test('with nothing waiting the line says nothing needs you', () => {
    setup();
    expect(screen.getByTestId('collection-health').textContent?.trim()).toBe('Nothing needs you.');
  });
});

describe('/collection overview', () => {
  test('lists each queue with something in it, then the empty ones on one line', () => {
    mockSummary({ ...clear, missing: { count: 3, since: new Date().toISOString() } });
    render(CollectionPage);
    const rows = screen.getAllByTestId('collection-queue');
    expect(rows).toHaveLength(1);
    expect(rows[0].textContent).toMatch(/3 tracks need a file/);
    expect(rows[0].querySelector('a')?.getAttribute('href')).toBe('/collection/missing');
    expect(screen.getByTestId('collection-clear').textContent?.trim()).toBe('No reports, duplicates, suspect sources.');
  });
});
