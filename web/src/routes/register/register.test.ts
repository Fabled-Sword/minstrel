import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, within } from '@testing-library/svelte';

vi.mock('#lib/branding.js', () => ({
  pageTitle: (s: string) => `${s} · Minstrel`
}));

vi.mock('$app/navigation', () => ({
  goto: vi.fn()
}));

vi.mock('#lib/auth/store.svelte.js', () => ({
  register: vi.fn(),
  restoreBackup: vi.fn(),
  getSetupStatus: vi.fn().mockResolvedValue({ setup_required: false }),
  user: { value: null }
}));

import RegisterPage from './+page.svelte';
import { getSetupStatus, register, restoreBackup } from '#lib/auth/store.svelte.js';
import { goto } from '$app/navigation';

afterEach(() => {
  vi.clearAllMocks();
  (getSetupStatus as ReturnType<typeof vi.fn>).mockResolvedValue({ setup_required: false });
});

describe('/register page', () => {
  test('renders username, password, confirm password, and invite token fields', () => {
    render(RegisterPage);
    expect(screen.getByLabelText(/username/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/^password$/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/confirm password/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/invite token/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /create account/i })).toBeInTheDocument();
  });

  test('rejects mismatched passwords without calling register', async () => {
    render(RegisterPage);
    await fireEvent.input(screen.getByLabelText(/username/i), { target: { value: 'newuser' } });
    await fireEvent.input(screen.getByLabelText(/^password$/i), { target: { value: 'abcd1234' } });
    await fireEvent.input(screen.getByLabelText(/confirm password/i), { target: { value: 'differentpw' } });
    await fireEvent.input(screen.getByLabelText(/invite token/i), { target: { value: 'abc123' } });
    await fireEvent.click(screen.getByRole('button', { name: /create account/i }));
    expect(register).not.toHaveBeenCalled();
    expect(screen.getByRole('alert').textContent).toMatch(/do not match/i);
  });

  test('calls register with form values and redirects on success', async () => {
    (register as ReturnType<typeof vi.fn>).mockResolvedValue(undefined);
    render(RegisterPage);
    await fireEvent.input(screen.getByLabelText(/username/i), { target: { value: 'newuser' } });
    await fireEvent.input(screen.getByLabelText(/^password$/i), { target: { value: 'abcd1234' } });
    await fireEvent.input(screen.getByLabelText(/confirm password/i), { target: { value: 'abcd1234' } });
    await fireEvent.input(screen.getByLabelText(/invite token/i), { target: { value: 'abc123' } });
    await fireEvent.click(screen.getByRole('button', { name: /create account/i }));
    await waitFor(() => {
      expect(register).toHaveBeenCalledWith(expect.objectContaining({
        username: 'newuser',
        password: 'abcd1234',
        inviteToken: 'abc123',
      }));
    });
    await waitFor(() => {
      expect(goto).toHaveBeenCalledWith('/', { replace: true });
    });
  });

  // Each refusal says what went wrong in words the visitor can act on.
  test.each([
    ['invite_invalid', /invite token is invalid/i],
    ['invite_required', /invite token is needed/i],
    ['username_taken', /username is already taken/i]
  ])('a refusal for %s says why', async (code, message) => {
    (register as ReturnType<typeof vi.fn>).mockRejectedValue({ code });
    render(RegisterPage);
    await fireEvent.input(screen.getByLabelText(/username/i), { target: { value: 'newuser' } });
    await fireEvent.input(screen.getByLabelText(/^password$/i), { target: { value: 'abcd1234' } });
    await fireEvent.input(screen.getByLabelText(/confirm password/i), { target: { value: 'abcd1234' } });
    await fireEvent.input(screen.getByLabelText(/invite token/i), { target: { value: 'abc123' } });
    await fireEvent.click(screen.getByRole('button', { name: /create account/i }));
    await waitFor(() => {
      expect(screen.getByRole('alert').textContent).toMatch(message);
    });
  });

  test('submit button disables and marks aria-busy while pending', async () => {
    let release!: () => void;
    (register as ReturnType<typeof vi.fn>).mockReturnValue(
      new Promise<void>((resolve) => { release = () => resolve(); })
    );
    render(RegisterPage);
    await fireEvent.input(screen.getByLabelText(/username/i), { target: { value: 'newuser' } });
    await fireEvent.input(screen.getByLabelText(/^password$/i), { target: { value: 'abcd1234' } });
    await fireEvent.input(screen.getByLabelText(/confirm password/i), { target: { value: 'abcd1234' } });
    await fireEvent.input(screen.getByLabelText(/invite token/i), { target: { value: 'abc123' } });
    await fireEvent.click(screen.getByRole('button', { name: /create account/i }));
    const btn = screen.getByRole('button', { name: /creating account/i });
    expect(btn).toBeDisabled();
    expect(btn).toHaveAttribute('aria-busy', 'true');
    release();
    await waitFor(() => expect(screen.getByRole('button', { name: /create account/i })).not.toBeDisabled());
  });

  test('on a new server, asks for the setup token instead of an invite and sends it', async () => {
    (getSetupStatus as ReturnType<typeof vi.fn>).mockResolvedValue({ setup_required: true });
    (register as ReturnType<typeof vi.fn>).mockResolvedValue(undefined);
    render(RegisterPage);
    const tokenField = await screen.findByLabelText(/setup token/i);
    expect(screen.queryByLabelText(/invite token/i)).toBeNull();

    await fireEvent.input(screen.getByLabelText(/username/i), { target: { value: 'operator' } });
    await fireEvent.input(screen.getByLabelText(/^password$/i), { target: { value: 'abcd1234' } });
    await fireEvent.input(screen.getByLabelText(/confirm password/i), { target: { value: 'abcd1234' } });
    await fireEvent.input(tokenField, { target: { value: ' 0123abcd ' } });
    await fireEvent.click(screen.getByRole('button', { name: /create account/i }));
    await waitFor(() => {
      expect(register).toHaveBeenCalledWith(expect.objectContaining({ setupToken: '0123abcd' }));
    });
  });

  test('explains a rejected setup token', async () => {
    (getSetupStatus as ReturnType<typeof vi.fn>).mockResolvedValue({ setup_required: true });
    (register as ReturnType<typeof vi.fn>).mockRejectedValue({ code: 'setup_token_invalid' });
    render(RegisterPage);
    const tokenField = await screen.findByLabelText(/setup token/i);
    await fireEvent.input(screen.getByLabelText(/username/i), { target: { value: 'operator' } });
    await fireEvent.input(screen.getByLabelText(/^password$/i), { target: { value: 'abcd1234' } });
    await fireEvent.input(screen.getByLabelText(/confirm password/i), { target: { value: 'abcd1234' } });
    await fireEvent.input(tokenField, { target: { value: 'nope' } });
    await fireEvent.click(screen.getByRole('button', { name: /create account/i }));
    await waitFor(() => {
      expect(screen.getByRole('alert').textContent).toMatch(/server log/i);
    });
  });

  test('links back to sign in', () => {
    render(RegisterPage);
    const link = screen.getByRole('link', { name: /sign in/i });
    expect(link).toHaveAttribute('href', '/login');
  });

  test('only a new server offers to restore a backup', async () => {
    render(RegisterPage);
    await waitFor(() => expect(getSetupStatus).toHaveBeenCalled());
    expect(screen.queryByRole('button', { name: /restore a backup/i })).toBeNull();
  });

  test('a new server restores a backup with the setup token, then sends you to sign in', async () => {
    (getSetupStatus as ReturnType<typeof vi.fn>).mockResolvedValue({ setup_required: true });
    (restoreBackup as ReturnType<typeof vi.fn>).mockResolvedValue({ accounts: 2, restarting: true });
    render(RegisterPage);
    await fireEvent.click(await screen.findByRole('button', { name: /restore a backup/i }));
    expect(screen.getByRole('heading', { name: /restore a backup/i })).toBeInTheDocument();
    expect(screen.queryByLabelText(/username/i)).toBeNull();

    const file = new File(['tar'], 'minstrel-20261102T030000Z.tar', { type: 'application/x-tar' });
    await fireEvent.change(screen.getByLabelText(/backup file/i), { target: { files: [file] } });
    await fireEvent.input(screen.getByLabelText(/setup token/i), { target: { value: ' 0123abcd ' } });
    await fireEvent.click(screen.getByRole('button', { name: /^restore$/i }));

    await waitFor(() => expect(restoreBackup).toHaveBeenCalledWith(file, '0123abcd'));
    const done = await screen.findByTestId('restore-done');
    expect(done.textContent).toMatch(/Restored 2 accounts\.\s+Minstrel is restarting to load them; in a few seconds, sign in with the password you had\./);
    expect(done.textContent).toMatch(/library scan finds each music file/);
    expect(done.textContent).toMatch(/Subsonic apps are signed out/);
    expect(within(done).getByRole('link', { name: /^sign in$/i })).toHaveAttribute('href', '/login');
  });

  test('a file that is not a backup says so', async () => {
    (getSetupStatus as ReturnType<typeof vi.fn>).mockResolvedValue({ setup_required: true });
    (restoreBackup as ReturnType<typeof vi.fn>).mockRejectedValue({ code: 'not_a_backup', status: 400 });
    render(RegisterPage);
    await fireEvent.click(await screen.findByRole('button', { name: /restore a backup/i }));
    const file = new File(['x'], 'notes.txt');
    await fireEvent.change(screen.getByLabelText(/backup file/i), { target: { files: [file] } });
    await fireEvent.input(screen.getByLabelText(/setup token/i), { target: { value: 'tok' } });
    await fireEvent.click(screen.getByRole('button', { name: /^restore$/i }));
    expect((await screen.findByRole('alert')).textContent).toMatch(/isn't a Minstrel backup/);
  });
});
