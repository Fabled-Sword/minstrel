import { beforeEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/svelte';
import { mockQuery } from '../../test-utils/query';

const setQueryData = vi.fn();
vi.mock('@tanstack/svelte-query', async (orig) => {
  const actual = (await orig()) as Record<string, unknown>;
  return { ...actual, useQueryClient: () => ({ setQueryData, invalidateQueries: vi.fn() }) };
});

vi.mock('#lib/api/notifications.js', async (orig) => {
  const actual = (await orig()) as Record<string, unknown>;
  return {
    ...actual,
    createNotificationSettingsQuery: vi.fn(),
    putNotificationSettings: vi.fn()
  };
});

const userState = vi.hoisted(() => ({ current: { id: '1', username: 'alice', is_admin: false } }));
vi.mock('#lib/auth/store.svelte.js', () => ({
  user: { get value() { return userState.current; } }
}));

const pushToast = vi.fn();
vi.mock('#lib/stores/toast.svelte.js', () => ({ pushToast: (...a: unknown[]) => pushToast(...a) }));

import NotificationSettings from './NotificationSettings.svelte';
import {
  createNotificationSettingsQuery,
  putNotificationSettings,
  type NotificationKindSetting,
  type NotificationSettings as Settings
} from '#lib/api/notifications.js';

const listenerKinds: NotificationKindSetting[] = [
  { kind: 'new_music', admin_only: false, inbox: true, phone: false, email: true }
];
const adminKinds: NotificationKindSetting[] = [
  { kind: 'tracks_missing', admin_only: true, inbox: true, phone: true, email: false }
];

function setSettings(s: Partial<Settings>) {
  const data: Settings = { kinds: listenerKinds, email_available: true, ...s };
  (createNotificationSettingsQuery as ReturnType<typeof vi.fn>).mockReturnValue(mockQuery({ data }));
  return data;
}

beforeEach(() => {
  vi.clearAllMocks();
  userState.current = { id: '1', username: 'alice', is_admin: false };
});

describe('NotificationSettings', () => {
  test('a listener sees their kinds with a toggle per channel and no admin heading', () => {
    setSettings({});
    render(NotificationSettings);
    expect(screen.getByRole('checkbox', { name: 'New music arrived: Inbox' })).toBeChecked();
    expect(screen.getByRole('checkbox', { name: 'New music arrived: Email' })).toBeChecked();
    expect(screen.queryByText('Library health')).toBeNull();
  });

  test('an admin also sees library health under its own heading', () => {
    userState.current = { id: '1', username: 'root', is_admin: true };
    setSettings({ kinds: [...listenerKinds, ...adminKinds] });
    render(NotificationSettings);
    expect(screen.getByText('Library health')).toBeInTheDocument();
    expect(screen.getByRole('checkbox', { name: 'Tracks gone missing: Email' })).not.toBeChecked();
  });

  test('toggling sends only that kind and channel, and shows the change at once', async () => {
    const data = setSettings({});
    (putNotificationSettings as ReturnType<typeof vi.fn>).mockResolvedValue(data);
    render(NotificationSettings);

    await fireEvent.click(screen.getByRole('checkbox', { name: 'New music arrived: Email' }));

    expect(putNotificationSettings).toHaveBeenCalledWith([{ kind: 'new_music', email: false }]);
    const optimistic = setQueryData.mock.calls[0][1] as Settings;
    expect(optimistic.kinds.find((k) => k.kind === 'new_music')?.email).toBe(false);
  });

  test('a failed save puts the switch back and says so', async () => {
    const data = setSettings({});
    (putNotificationSettings as ReturnType<typeof vi.fn>).mockRejectedValue(new Error('offline'));
    render(NotificationSettings);

    await fireEvent.click(screen.getByRole('checkbox', { name: 'New music arrived: Phone' }));

    await waitFor(() => expect(pushToast).toHaveBeenCalled());
    expect(setQueryData).toHaveBeenLastCalledWith(['notificationSettings'], data);
  });

  test('inbox off disables phone and email for that kind', () => {
    setSettings({
      kinds: [{ kind: 'new_music', admin_only: false, inbox: false, phone: true, email: true }]
    });
    render(NotificationSettings);
    expect(screen.getByRole('checkbox', { name: 'New music arrived: Phone' })).toBeDisabled();
    expect(screen.getByRole('checkbox', { name: 'New music arrived: Email' })).toBeDisabled();
    expect(screen.getByRole('checkbox', { name: 'New music arrived: Inbox' })).toBeEnabled();
  });

  test('no email address: the email column is off and points at the profile', () => {
    setSettings({ email_available: false, email_unavailable_reason: 'no_address' });
    render(NotificationSettings);
    expect(screen.getByRole('checkbox', { name: 'New music arrived: Email' })).toBeDisabled();
    expect(screen.getByRole('link', { name: 'add an email address in your profile' })).toHaveAttribute(
      'href',
      '/settings/account#profile'
    );
  });

  test('no SMTP: an admin is sent to the SMTP settings, a listener is just told', () => {
    setSettings({ email_available: false, email_unavailable_reason: 'smtp_not_configured' });
    const { unmount } = render(NotificationSettings);
    expect(screen.getByTestId('email-unavailable')).toHaveTextContent("this server doesn't send email");
    expect(screen.queryByRole('link', { name: "SMTP isn't set up" })).toBeNull();
    unmount();

    userState.current = { id: '1', username: 'root', is_admin: true };
    render(NotificationSettings);
    expect(screen.getByRole('link', { name: "SMTP isn't set up" })).toHaveAttribute(
      'href',
      '/admin/email'
    );
  });
});
