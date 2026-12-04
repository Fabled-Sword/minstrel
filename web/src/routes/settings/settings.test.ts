import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen } from '@testing-library/svelte';
import { createRawSnippet } from 'svelte';
import { pageUrlModule } from '#test-utils/mocks/appState.js';

const state = vi.hoisted(() => ({ pageUrl: new URL('http://localhost/settings/account') }));
vi.mock('$app/state', () => pageUrlModule(state));

import SettingsLayout from './+layout.svelte';
import { load } from './+page';

const children = createRawSnippet(() => ({ render: () => `<p data-testid="section-body">body</p>` }));

afterEach(() => vi.clearAllMocks());

function setup(path: string) {
  state.pageUrl = new URL(`http://localhost${path}`);
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  return render(SettingsLayout, { children } as any);
}

describe('/settings', () => {
  test('the sections run down the left, Account first, the current one marked', () => {
    setup('/settings/connections');
    const nav = screen.getByRole('navigation', { name: /settings sections/i });
    const links = Array.from(nav.querySelectorAll('a')).map((a) => [a.getAttribute('href'), a.textContent?.trim()]);
    expect(links).toEqual([
      ['/settings/account', 'Account'],
      ['/settings/playback', 'Playback'],
      ['/settings/appearance', 'Appearance'],
      ['/settings/notifications', 'Notifications'],
      ['/settings/connections', 'Connections'],
      ['/settings/about', 'About']
    ]);
    expect(screen.getByRole('link', { name: 'Connections' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByRole('link', { name: 'Account' })).not.toHaveAttribute('aria-current');
    expect(screen.getByTestId('section-body')).toBeTruthy();
  });

  test('a bare /settings lands on Account', () => {
    let thrown: unknown;
    try {
      load();
    } catch (e) {
      thrown = e;
    }
    expect(thrown).toMatchObject({ status: 308, location: '/settings/account' });
  });
});
