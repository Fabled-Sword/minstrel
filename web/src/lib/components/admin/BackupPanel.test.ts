import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/svelte';
import type { BackupStatus } from '#lib/api/admin.js';

vi.mock('#lib/api/admin.js', () => ({
  getBackups: vi.fn(),
  saveBackups: vi.fn(),
  testBackups: vi.fn(),
  runBackup: vi.fn()
}));

vi.mock('#lib/stores/toast.svelte.js', () => ({ pushToast: vi.fn() }));

import BackupPanel from './BackupPanel.svelte';
import { getBackups, runBackup, saveBackups, testBackups } from '#lib/api/admin.js';
import { pushToast } from '#lib/stores/toast.svelte.js';

const base: BackupStatus = {
  config: {
    enabled: true,
    destination: 's3',
    folder: '',
    endpoint: 'https://s3.example.com',
    bucket: 'minstrel',
    access_key: 'ak',
    has_secret_key: true,
    run_hour: 3,
    upload_limit_kib: 4096,
    include_music: false
  },
  state: 'ok',
  problems: [],
  running_since: null,
  last_success: '2026-11-02T03:00:00Z',
  failing_since: null,
  next_run: '2026-11-03T03:00:00Z',
  run_limit_seconds: 1800,
  runs: [
    {
      id: 'r1',
      trigger: 'schedule',
      status: 'succeeded',
      started_at: '2026-11-02T03:00:00Z',
      finished_at: '2026-11-02T03:00:09Z',
      location: 'database/minstrel-20261102T030000Z.tar',
      bytes: 12_000_000,
      error: '',
      music_files: 0,
      music_bytes: 0,
      music_note: ''
    }
  ],
  music: null
};

function status(over: Partial<BackupStatus> = {}): BackupStatus {
  return { ...base, ...over, config: { ...base.config, ...over.config } };
}

afterEach(() => {
  vi.clearAllMocks();
  vi.useRealTimers();
});

async function renderPanel(s: BackupStatus = base) {
  vi.mocked(getBackups).mockResolvedValue(s);
  render(BackupPanel);
  await screen.findByTestId('backup-verdict');
}

const verdict = () => screen.getByTestId('backup-verdict').textContent?.replace(/\s+/g, ' ') ?? '';

describe('BackupPanel', () => {
  test('leads with the verdict and lists the latest runs', async () => {
    await renderPanel();
    expect(verdict()).toMatch(/^ ?Backed up /);
    expect(verdict()).toMatch(/Next backup /);
    const runs = screen.getByRole('list', { name: /latest backups/i });
    expect(runs.textContent).toMatch(/Scheduled · database\/minstrel-20261102T030000Z\.tar · 12\.0 MB/);
    expect(runs.textContent).toMatch(/Saved/);
  });

  test('a failing backup says since when and why', async () => {
    await renderPanel(
      status({
        state: 'failing',
        failing_since: '2026-11-02T03:00:00Z',
        runs: [{ ...base.runs[0], status: 'failed', error: 'HTTP 403 SignatureDoesNotMatch: the secret key is wrong' }]
      })
    );
    expect(verdict()).toMatch(/Backups failing since /);
    expect(verdict()).toMatch(/the secret key is wrong/);
  });

  test('switched on but not set up: names what is missing and holds Back up now', async () => {
    await renderPanel(status({ state: 'incomplete', problems: ['Enter the secret key.'], next_run: null }));
    expect(verdict()).toMatch(/not set up yet/);
    expect(verdict()).toMatch(/Enter the secret key\./);
    expect(screen.getByRole('button', { name: /back up now/i })).toHaveProperty('disabled', true);
  });

  test('switched off reads as off, without nagging about the destination', async () => {
    await renderPanel(status({ state: 'off', config: { ...base.config, enabled: false }, problems: ['Enter the secret key.'] }));
    expect(verdict()).toMatch(/^ ?Off\./);
    expect(verdict()).not.toMatch(/secret key/);
  });

  test('Back up now starts a run and polls only while it runs', async () => {
    vi.useFakeTimers();
    vi.mocked(runBackup).mockResolvedValue();
    const running = status({ running_since: '2026-11-02T10:00:00Z' });
    vi.mocked(getBackups).mockResolvedValueOnce(base).mockResolvedValueOnce(running).mockResolvedValueOnce(running).mockResolvedValue(base);
    render(BackupPanel);
    await vi.waitFor(() => screen.getByTestId('backup-verdict'));

    await fireEvent.click(screen.getByRole('button', { name: /back up now/i }));
    await vi.waitFor(() => expect(runBackup).toHaveBeenCalled());
    await vi.waitFor(() => expect(verdict()).toMatch(/Backing up, since /));
    expect(pushToast).toHaveBeenCalledWith('Backup started.');

    await vi.advanceTimersByTimeAsync(3000);
    await vi.advanceTimersByTimeAsync(3000);
    await vi.waitFor(() => expect(verdict()).toMatch(/Backed up /));
    const calls = vi.mocked(getBackups).mock.calls.length;
    await vi.advanceTimersByTimeAsync(30_000);
    expect(vi.mocked(getBackups).mock.calls.length).toBe(calls);
  });

  test('a stuck run stops being polled after the run limit and a margin', async () => {
    vi.useFakeTimers();
    vi.mocked(getBackups).mockResolvedValue(status({ running_since: '2026-11-02T10:00:00Z', run_limit_seconds: 60 }));
    render(BackupPanel);
    await vi.waitFor(() => screen.getByTestId('backup-verdict'));
    // 60 s limit + 5 min margin, and a little more.
    await vi.advanceTimersByTimeAsync(7 * 60 * 1000);
    const calls = vi.mocked(getBackups).mock.calls.length;
    await vi.advanceTimersByTimeAsync(60_000);
    expect(vi.mocked(getBackups).mock.calls.length).toBe(calls);
  });

  test('never shows the stored secret key, and sends one only when typed', async () => {
    vi.mocked(saveBackups).mockResolvedValue(base);
    await renderPanel();
    const key = screen.getByLabelText(/secret key/i) as HTMLInputElement;
    expect(key.value).toBe('');
    expect(key.placeholder).toBe('Key saved · leave empty to keep it');
    const save = screen.getByRole('button', { name: /^save$/i });
    expect(save).toHaveProperty('disabled', true);

    await fireEvent.input(screen.getByLabelText(/^bucket$/i), { target: { value: 'music-backup' } });
    await fireEvent.click(save);
    await waitFor(() =>
      expect(saveBackups).toHaveBeenCalledWith({
        enabled: true,
        destination: 's3',
        folder: '',
        endpoint: 'https://s3.example.com',
        bucket: 'music-backup',
        access_key: 'ak',
        secret_key: '',
        run_hour: 3,
        upload_limit_kib: 4096,
        include_music: false
      })
    );
  });

  test('Remove takes the saved secret key away, and leaves the rest as saved', async () => {
    vi.mocked(saveBackups).mockResolvedValue(base);
    await renderPanel();
    await fireEvent.input(screen.getByLabelText(/^bucket$/i), { target: { value: 'not-saved-yet' } });
    await fireEvent.click(screen.getByRole('button', { name: /^remove$/i }));
    await waitFor(() =>
      expect(saveBackups).toHaveBeenCalledWith(
        expect.objectContaining({ bucket: base.config.bucket, secret_key: '', clear_secret_key: true })
      )
    );
  });

  test('Test destination checks the form as typed and says what it found', async () => {
    vi.mocked(testBackups).mockResolvedValue({ backups: 3, latest: '2026-11-02T03:00:05Z' });
    await renderPanel();
    await fireEvent.click(screen.getByRole('button', { name: /test destination/i }));
    const out = await screen.findByTestId('backup-test');
    expect(out.textContent).toMatch(/Reached it\.\s+3 backups there, the newest from /);
  });

  test('a refused test shows the destination’s answer', async () => {
    vi.mocked(testBackups).mockRejectedValue({
      code: 'destination_failed',
      message: 'HTTP 404 NoSuchBucket: there is no bucket by that name'
    });
    await renderPanel();
    await fireEvent.click(screen.getByRole('button', { name: /test destination/i }));
    expect((await screen.findByTestId('backup-test')).textContent).toMatch(
      /Couldn't reach the backup destination\. HTTP 404 NoSuchBucket/
    );
  });

  test('with the music included, says how much of the library the backup holds', async () => {
    await renderPanel(
      status({
        config: { ...base.config, include_music: true },
        music: { total_files: 10, total_bytes: 300_000_000, sent_files: 4, sent_bytes: 120_000_000, refused_files: 0, refused: [] },
        runs: [
          {
            ...base.runs[0],
            music_files: 4,
            music_bytes: 120_000_000,
            music_note: 'Music stopped for tonight after 6 hours; it carries on with the next backup.'
          }
        ]
      })
    );
    const music = screen.getByTestId('backup-music').textContent?.replace(/\s+/g, ' ') ?? '';
    expect(music).toMatch(/4 of 10 files backed up · 120 MB of 300 MB/);
    expect(music).toMatch(/The rest goes with the next backups\./);
    const runs = screen.getByRole('list', { name: /latest backups/i }).textContent?.replace(/\s+/g, ' ') ?? '';
    expect(runs).toMatch(/Music: 4 files · 120 MB/);
    expect(runs).toMatch(/carries on with the next backup/);
  });

  test('a file the destination refused is named with its answer', async () => {
    await renderPanel(
      status({
        config: { ...base.config, include_music: true },
        music: {
          total_files: 2,
          total_bytes: 20,
          sent_files: 1,
          sent_bytes: 10,
          refused_files: 1,
          refused: [{ path: '/music/A/one.flac', error: 'HTTP 403 AccessDenied: object is locked', at: '2026-11-02T03:00:09Z' }]
        }
      })
    );
    const refused = screen.getByRole('list', { name: /refused files/i });
    expect(refused.textContent).toMatch(/\/music\/A\/one\.flac/);
    expect(refused.textContent).toMatch(/object is locked/);
    expect(screen.getByTestId('backup-music').textContent).not.toMatch(/The rest goes/);
  });

  test('the music switch is off by default and, switched on, says how a changed file is kept', async () => {
    vi.mocked(saveBackups).mockResolvedValue(base);
    await renderPanel();
    const music = screen.getByRole('switch', { name: /include the music/i }) as HTMLInputElement;
    expect(music.checked).toBe(false);
    expect(screen.queryByTestId('backup-music-retention')).toBeNull();
    await fireEvent.click(music);
    expect(screen.getByTestId('backup-music-retention').textContent).toMatch(/retention/);
    await fireEvent.click(screen.getByRole('button', { name: /^save$/i }));
    await waitFor(() => expect(saveBackups).toHaveBeenCalledWith(expect.objectContaining({ include_music: true })));
  });

  test('the folder destination asks for a path, not a bucket', async () => {
    await renderPanel(status({ config: { ...base.config, destination: 'folder', folder: '/backups' } }));
    expect(screen.getByRole('textbox', { name: /^folder$/i })).toHaveProperty('value', '/backups');
    expect(screen.queryByLabelText(/^bucket$/i)).toBeNull();
  });
});
