import { createQuery } from '@tanstack/svelte-query';
import { api } from './client';
import { qk } from './queries';

// The notifications inbox. The server renders title, body and link per
// kind, so every client says the same thing and this module never has to know
// what a kind means.

export type NotificationItem = {
  id: string;
  kind: string;
  title: string;
  body: string;
  link: string;
  created_at: string;
  read_at: string | null;
};

export type NotificationPage = {
  items: NotificationItem[];
  unread_count: number;
  next_before?: string;
};

// The bell polls as a fallback for a dropped live-event stream; the
// `notification.created` event is what makes it prompt. A minute is slow
// enough to cost nothing and quick enough that a missed nudge is not missed
// for long. Polling pauses while the tab is hidden (TanStack's default).
export const NOTIFICATIONS_POLL_MS = 60_000;
export const NOTIFICATIONS_PAGE_SIZE = 30;

export async function listNotifications(before?: string): Promise<NotificationPage> {
  const params = new URLSearchParams({ limit: String(NOTIFICATIONS_PAGE_SIZE) });
  if (before) params.set('before', before);
  return api.get<NotificationPage>(`/api/me/notifications?${params}`);
}

export async function unreadNotificationCount(): Promise<number> {
  const res = await api.get<{ unread_count: number }>('/api/me/notifications/unread-count');
  return res.unread_count;
}

export async function markNotificationRead(id: string): Promise<void> {
  await api.post(`/api/me/notifications/${encodeURIComponent(id)}/read`, {});
}

/** upTo limits it to notices created at or before then, so one the inbox never showed stays unread. */
export async function markAllNotificationsRead(upTo?: string): Promise<void> {
  await api.post('/api/me/notifications/read-all', upTo ? { up_to: upTo } : {});
}

/**
 * The read-all cutoff for what the inbox shows: the newest notice, plus a
 * millisecond. The server keeps microseconds and Date only milliseconds, so
 * without the rounding up the newest notice would stay unread.
 */
export function readAllCutoff(items: NotificationItem[]): string | undefined {
  const newest = Math.max(...items.map((i) => Date.parse(i.created_at)).filter((t) => !Number.isNaN(t)));
  return Number.isFinite(newest) ? new Date(newest + 1).toISOString() : undefined;
}

export function createNotificationsQuery() {
  return createQuery(() => ({
    queryKey: qk.notifications(),
    queryFn: () => listNotifications(),
    staleTime: 30_000,
    refetchInterval: NOTIFICATIONS_POLL_MS
  }));
}

export function createUnreadCountQuery() {
  return createQuery(() => ({
    queryKey: qk.notificationsUnread(),
    queryFn: unreadNotificationCount,
    staleTime: 30_000,
    refetchInterval: NOTIFICATIONS_POLL_MS
  }));
}

/** The badge's text: nothing at zero, the count up to nine, then "9+". */
export function badgeLabel(count: number): string {
  if (count <= 0) return '';
  return count > 9 ? '9+' : String(count);
}

// Per-user settings: which channels each kind reaches. Kinds the user cannot
// receive (admin kinds, for a non-admin) are not listed at all.
export type NotificationKindSetting = {
  kind: string;
  admin_only: boolean;
  inbox: boolean;
  phone: boolean;
  email: boolean;
};

export type NotificationChannel = 'inbox' | 'phone' | 'email';

export type NotificationSettings = {
  kinds: NotificationKindSetting[];
  email_available: boolean;
  email_unavailable_reason?: 'no_address' | 'smtp_not_configured';
};

export type NotificationSettingChange = { kind: string } & Partial<Record<NotificationChannel, boolean>>;

export async function getNotificationSettings(): Promise<NotificationSettings> {
  return api.get<NotificationSettings>('/api/me/notification-settings');
}

// Partial: only what the user touched, so two quick toggles on different rows
// cannot overwrite each other on the server.
export async function putNotificationSettings(
  changes: NotificationSettingChange[]
): Promise<NotificationSettings> {
  return api.put<NotificationSettings>('/api/me/notification-settings', { kinds: changes });
}

export function createNotificationSettingsQuery() {
  return createQuery(() => ({
    queryKey: qk.notificationSettings(),
    queryFn: getNotificationSettings,
    staleTime: 60_000
  }));
}

/** Short row labels, menu-style. Unknown kinds show their key. */
export const NOTIFICATION_KIND_LABELS: Record<string, string> = {
  new_music: 'New music arrived',
  quarantine_flagged: 'Tracks flagged',
  scan_failed: 'Library scan failed',
  tracks_missing: 'Tracks gone missing',
  duplicates_found: 'Duplicates to review',
  duplicates_resolved: 'Duplicates resolved',
  playback_errors: 'Playback errors'
};
