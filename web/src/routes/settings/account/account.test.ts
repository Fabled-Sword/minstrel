import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/svelte';

vi.mock('#lib/api/me.js', () => ({
  getMyProfile: vi.fn(),
  updateProfile: vi.fn(),
  changePassword: vi.fn(),
  // ActiveSessions, the page's last group.
  listSessions: vi.fn().mockResolvedValue([]),
  revokeSession: vi.fn(),
  revokeOtherSessions: vi.fn()
}));
vi.mock('#lib/api/client.js', async (importOriginal) => ({
  ...(await importOriginal<typeof import('#lib/api/client.js')>()),
  api: { get: vi.fn() }
}));
vi.mock('#lib/stores/toast.svelte.js', () => ({ pushToast: vi.fn() }));

import AccountPage from './+page.svelte';
import { getMyProfile, updateProfile, changePassword } from '#lib/api/me.js';
import { api } from '#lib/api/client.js';
import { pushToast } from '#lib/stores/toast.svelte.js';

const alice = { id: '1', username: 'alice', display_name: 'Alice', email: 'alice@example.com', is_admin: false };

afterEach(() => vi.clearAllMocks());

function setup(profile: typeof alice | Error = alice) {
  if (profile instanceof Error) vi.mocked(getMyProfile).mockRejectedValue(profile);
  else vi.mocked(getMyProfile).mockResolvedValue(profile);
  vi.mocked(api.get).mockRejectedValue(new Error('no apk'));
  return render(AccountPage);
}

describe('Settings › Account', () => {
  test('the form holds what is stored, and Save is off until something changes', async () => {
    setup();
    await waitFor(() => expect(screen.getByLabelText(/display name/i)).toHaveValue('Alice'));
    expect(screen.getByLabelText(/^email/i)).toHaveValue('alice@example.com');
    expect(screen.getByText('alice')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /save profile/i })).toBeDisabled();
  });

  // A blank field reads as "clear" on the server, so a form that sent blanks
  // would wipe the name and the email in one click.
  test('changing the display name sends the display name alone, never a blank email', async () => {
    setup();
    vi.mocked(updateProfile).mockResolvedValue({ ...alice, display_name: 'Al' });
    const name = screen.getByLabelText(/display name/i);
    await waitFor(() => expect(name).toHaveValue('Alice'));
    await fireEvent.input(name, { target: { value: 'Al' } });
    await fireEvent.click(screen.getByRole('button', { name: /save profile/i }));
    await waitFor(() => expect(updateProfile).toHaveBeenCalledWith({ display_name: 'Al' }));
    expect(pushToast).toHaveBeenCalledWith('Profile saved.');
  });

  test('a profile that would not load offers a retry and no Save', async () => {
    setup(new Error('down'));
    expect(await screen.findByText(/couldn't load your profile/i)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /save profile/i })).toBeNull();
    expect(screen.getByRole('button', { name: /try again/i })).toBeInTheDocument();
  });

  test('mismatched passwords are refused before the server is asked', async () => {
    setup();
    await fireEvent.input(screen.getByLabelText(/current password/i), { target: { value: 'oldpw1234' } });
    await fireEvent.input(screen.getByLabelText(/^new password/i), { target: { value: 'newpw1234' } });
    await fireEvent.input(screen.getByLabelText(/confirm new password/i), { target: { value: 'different1' } });
    await fireEvent.click(screen.getByRole('button', { name: /change password/i }));
    expect(changePassword).not.toHaveBeenCalled();
    expect(pushToast).toHaveBeenCalledWith('Passwords do not match.', 'error');
  });

  test('matched passwords call changePassword(current, new)', async () => {
    setup();
    vi.mocked(changePassword).mockResolvedValue(undefined);
    await fireEvent.input(screen.getByLabelText(/current password/i), { target: { value: 'oldpw1234' } });
    await fireEvent.input(screen.getByLabelText(/^new password/i), { target: { value: 'newpw1234' } });
    await fireEvent.input(screen.getByLabelText(/confirm new password/i), { target: { value: 'newpw1234' } });
    await fireEvent.click(screen.getByRole('button', { name: /change password/i }));
    await waitFor(() => expect(changePassword).toHaveBeenCalledWith('oldpw1234', 'newpw1234', false));
  });

  test('ticking "Sign out Subsonic apps too" asks the server to sign them out', async () => {
    setup();
    vi.mocked(changePassword).mockResolvedValue(undefined);
    await fireEvent.input(screen.getByLabelText(/current password/i), { target: { value: 'oldpw1234' } });
    await fireEvent.input(screen.getByLabelText(/^new password/i), { target: { value: 'newpw1234' } });
    await fireEvent.input(screen.getByLabelText(/confirm new password/i), { target: { value: 'newpw1234' } });
    await fireEvent.click(screen.getByLabelText(/sign out subsonic apps too/i));
    await fireEvent.click(screen.getByRole('button', { name: /change password/i }));
    await waitFor(() => expect(changePassword).toHaveBeenCalledWith('oldpw1234', 'newpw1234', true));
    expect(pushToast).toHaveBeenCalledWith(
      'Password changed. Your other devices and Subsonic apps have been signed out.',
    );
  });

  test('the Android app leads the page when the server bundles it', async () => {
    vi.mocked(getMyProfile).mockResolvedValue(alice);
    vi.mocked(api.get).mockResolvedValue({ version: '2026.10.10.2300', apk_url: '/api/client/apk', size_bytes: 31_457_280 });
    const { container } = render(AccountPage);
    const download = await screen.findByRole('link', { name: /download/i });
    expect(download).toHaveAttribute('href', '/api/client/apk');
    expect(screen.getByText(/2026\.10\.10\.2300 · 31\.5 MB/)).toBeInTheDocument();
    const titles = Array.from(container.querySelectorAll('h2')).map((h) => h.textContent?.trim());
    expect(titles[0]).toBe('Android app');
  });
});
