import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, within } from '@testing-library/svelte';
import { readable } from 'svelte/store';
import type { LBStatus } from '#lib/api/listenbrainz.js';

vi.mock('#lib/api/listenbrainz.js', () => ({
  createLBStatusQuery: vi.fn(),
  createTokenMutation: vi.fn(),
  createEnabledMutation: vi.fn()
}));
vi.mock('#lib/api/me.js', () => ({
  regenerateAPIToken: vi.fn(),
  getSubsonicPasswordStatus: vi.fn().mockResolvedValue({ enabled: false }),
  generateSubsonicPassword: vi.fn(),
  clearSubsonicPassword: vi.fn()
}));
vi.mock('#lib/stores/toast.svelte.js', () => ({ pushToast: vi.fn() }));

import ConnectionsPage from './+page.svelte';
import { createLBStatusQuery, createTokenMutation, createEnabledMutation } from '#lib/api/listenbrainz.js';
import {
  regenerateAPIToken,
  getSubsonicPasswordStatus,
  generateSubsonicPassword,
  clearSubsonicPassword
} from '#lib/api/me.js';

const HOUR = 3_600_000;

function setup(lb: LBStatus = { enabled: false, token_set: false, last_scrobbled_at: null }, mutate = vi.fn()) {
  vi.mocked(createLBStatusQuery).mockReturnValue(
    readable({ data: lb, isPending: false, isError: false }) as unknown as ReturnType<typeof createLBStatusQuery>
  );
  const mutation = () =>
    readable({ isPending: false, mutate, mutateAsync: vi.fn() }) as unknown as ReturnType<typeof createTokenMutation>;
  vi.mocked(createTokenMutation).mockReturnValue(mutation());
  vi.mocked(createEnabledMutation).mockReturnValue(mutation() as unknown as ReturnType<typeof createEnabledMutation>);
  return render(ConnectionsPage);
}

afterEach(() => vi.clearAllMocks());

describe('Settings › Connections — ListenBrainz', () => {
  test('with no token: says not connected, asks for one, and sending is off', () => {
    setup();
    expect(screen.getByTestId('lb-state')).toHaveTextContent('Not connected');
    expect(screen.getByPlaceholderText(/paste your token/i)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'listenbrainz.org/profile' })).toBeInTheDocument();
    expect(screen.getByRole('switch', { name: /send my plays/i })).toBeDisabled();
  });

  test('Save sends the typed token', async () => {
    const mutate = vi.fn();
    setup(undefined, mutate);
    await fireEvent.input(screen.getByPlaceholderText(/paste your token/i), { target: { value: 'mytoken' } });
    await fireEvent.click(screen.getByRole('button', { name: /^save$/i }));
    expect(mutate).toHaveBeenCalledWith('mytoken', expect.anything());
  });

  test('a saved token can be removed', async () => {
    const mutate = vi.fn();
    setup({ enabled: false, token_set: true, last_scrobbled_at: null }, mutate);
    expect(screen.getByTestId('lb-state')).toHaveTextContent('Connected · not sending plays');
    expect(screen.getByText('Saved')).toBeInTheDocument();
    await fireEvent.click(screen.getByRole('button', { name: /remove/i }));
    expect(mutate).toHaveBeenCalledWith('');
  });

  test('sending plays says when the last one went', () => {
    setup({ enabled: true, token_set: true, last_scrobbled_at: new Date(Date.now() - 3 * HOUR).toISOString() });
    expect(screen.getByTestId('lb-state')).toHaveTextContent('Sending plays · last one 3h ago');
    expect(screen.getByRole('switch', { name: /send my plays/i })).toBeChecked();
  });
});

describe('Settings › Connections — Subsonic apps', () => {
  test('Regenerate asks for a second click, then shows the new token once', async () => {
    setup();
    vi.mocked(regenerateAPIToken).mockResolvedValue({ api_token: 'new_tok_xyz' });
    expect(screen.queryByTestId('secret')).toBeNull();
    await fireEvent.click(screen.getByRole('button', { name: /^regenerate$/i }));
    expect(regenerateAPIToken).not.toHaveBeenCalled();
    await fireEvent.click(screen.getByRole('button', { name: /click again to confirm/i }));
    await waitFor(() => expect(screen.getByTestId('secret')).toHaveTextContent('new_tok_xyz'));
    expect(screen.getByRole('button', { name: 'Copy API token' })).toBeInTheDocument();
  });

  test('with no Subsonic password, Generate makes one on the first click and shows it once', async () => {
    vi.mocked(getSubsonicPasswordStatus).mockResolvedValue({ enabled: false });
    vi.mocked(generateSubsonicPassword).mockResolvedValue({ password: 'gen_pw_123' });
    setup();
    await waitFor(() => expect(screen.getByTestId('subsonic-state')).toHaveTextContent('Off'));
    expect(screen.queryByRole('button', { name: /turn off/i })).toBeNull();
    await fireEvent.click(screen.getByRole('button', { name: /^generate$/i }));
    await waitFor(() => expect(generateSubsonicPassword).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(screen.getByTestId('secret')).toHaveTextContent('gen_pw_123'));
    expect(screen.getByTestId('subsonic-state')).toHaveTextContent('On');
  });

  test('with one set, Regenerate and Turn off each need a second click', async () => {
    vi.mocked(getSubsonicPasswordStatus).mockResolvedValue({ enabled: true });
    vi.mocked(clearSubsonicPassword).mockResolvedValue(undefined);
    setup();
    const actions = await screen.findByTestId('subsonic-actions');
    const turnOff = await within(actions).findByRole('button', { name: /turn off/i });
    const regen = within(actions).getByRole('button', { name: /^regenerate$/i });

    await fireEvent.click(regen);
    expect(generateSubsonicPassword).not.toHaveBeenCalled();
    expect(regen).toHaveTextContent(/click again to confirm/i);

    await fireEvent.click(turnOff);
    expect(clearSubsonicPassword).not.toHaveBeenCalled();
    await fireEvent.click(turnOff);
    await waitFor(() => expect(clearSubsonicPassword).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(screen.getByTestId('subsonic-state')).toHaveTextContent('Off'));
  });
});
