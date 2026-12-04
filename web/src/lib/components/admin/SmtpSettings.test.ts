import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/svelte';
import { mockQuery } from '../../../test-utils/query';
import type { SMTPConfig } from '#lib/api/admin.js';

vi.mock('@tanstack/svelte-query', async (orig) => {
  const actual = (await orig()) as Record<string, unknown>;
  return { ...actual, useQueryClient: () => ({ invalidateQueries: vi.fn() }) };
});

vi.mock('#lib/api/admin.js', () => ({
  createSMTPConfigQuery: vi.fn(),
  updateSMTPConfig: vi.fn(),
  testSMTPConfig: vi.fn()
}));

import SmtpSettings from './SmtpSettings.svelte';
import { createSMTPConfigQuery, updateSMTPConfig, testSMTPConfig } from '#lib/api/admin.js';

const configured: SMTPConfig = {
  enabled: true,
  host: 'smtp.example.com',
  port: 587,
  username: 'user@example.com',
  password: '***',
  from_address: 'noreply@example.com',
  from_name: 'Minstrel',
  use_tls: true
};

afterEach(() => vi.clearAllMocks());

function setup(q = mockQuery({ data: configured })) {
  vi.mocked(createSMTPConfigQuery).mockReturnValue(q as never);
  return render(SmtpSettings);
}

describe('SmtpSettings', () => {
  test('the saved settings fill the rows, and a saved password is kept unless one is typed', async () => {
    setup();
    expect((screen.getByLabelText(/^server$/i) as HTMLInputElement).value).toBe('smtp.example.com');
    expect(screen.getByPlaceholderText(/saved · leave empty to keep it/i)).toBeInTheDocument();
    vi.mocked(updateSMTPConfig).mockResolvedValue(undefined as never);
    await fireEvent.click(screen.getByRole('button', { name: /^save$/i }));
    await waitFor(() => expect(updateSMTPConfig).toHaveBeenCalledWith(expect.objectContaining({ host: 'smtp.example.com', password: '' })));
  });

  test('a typed password is sent', async () => {
    setup();
    vi.mocked(updateSMTPConfig).mockResolvedValue(undefined as never);
    await fireEvent.input(screen.getByLabelText(/^password$/i), { target: { value: 'newsecret' } });
    await fireEvent.click(screen.getByRole('button', { name: /^save$/i }));
    await waitFor(() => expect(updateSMTPConfig).toHaveBeenCalledWith(expect.objectContaining({ password: 'newsecret' })));
  });

  test('Send test email sends one, and with no address on file says where to set it', async () => {
    setup();
    vi.mocked(testSMTPConfig).mockRejectedValueOnce({ code: 'no_email_on_file' });
    await fireEvent.click(screen.getByRole('button', { name: /send test email/i }));
    await waitFor(() => expect(testSMTPConfig).toHaveBeenCalled());
    await waitFor(() => expect(screen.getByTestId('toast').textContent).toMatch(/set your email in settings › account/i));
  });

  test('when the settings fail to load, Save is off, so defaults are never written over them', () => {
    setup(mockQuery({ isError: true, error: { code: 'server_error' } }));
    expect(screen.getByTestId('smtp-error')).toBeInTheDocument();
    expect((screen.getByRole('button', { name: /^save$/i }) as HTMLButtonElement).disabled).toBe(true);
  });
});
