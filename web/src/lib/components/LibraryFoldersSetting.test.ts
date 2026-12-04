import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/svelte';
import type { LibraryFolders } from '#lib/api/admin.js';

vi.mock('#lib/api/admin.js', () => ({
  getLibraryFolders: vi.fn(),
  updateLibraryFolders: vi.fn()
}));

vi.mock('#lib/stores/toast.svelte.js', () => ({ pushToast: vi.fn() }));

import LibraryFoldersSetting from './LibraryFoldersSetting.svelte';
import { getLibraryFolders, updateLibraryFolders } from '#lib/api/admin.js';
import { pushToast } from '#lib/stores/toast.svelte.js';

// The mount moved: the server can no longer see /music.
const before: LibraryFolders = {
  saved: false,
  folders: [{ path: '/music', present: false, tracks: 12000 }]
};

afterEach(() => vi.clearAllMocks());

async function renderSetting(f: LibraryFolders = before) {
  vi.mocked(getLibraryFolders).mockResolvedValue(f);
  const onSaved = vi.fn();
  render(LibraryFoldersSetting, { onSaved });
  await screen.findByTestId('library-folders');
  return onSaved;
}

describe('LibraryFoldersSetting', () => {
  test('lists the folders, says where they come from, and flags one the server cannot see', async () => {
    await renderSetting();
    expect(screen.getByTestId('library-folders').textContent).toBe('/music');
    expect(screen.getByText(/MINSTREL_LIBRARY_SCAN_PATHS/)).toBeInTheDocument();
    expect(screen.getByTestId('folder-missing').textContent).toMatch(/can't see \/music, which holds 12,000 tracks/);
  });

  test('changing a folder moves its tracks there', async () => {
    const onSaved = await renderSetting();
    vi.mocked(updateLibraryFolders).mockResolvedValue({
      saved: true,
      moved: 12000,
      folders: [{ path: '/data/music', present: true, tracks: 12000 }]
    });
    await fireEvent.click(screen.getByRole('button', { name: 'Change' }));
    await fireEvent.input(screen.getByRole('textbox', { name: 'Folder 1' }), { target: { value: '/data/music' } });
    expect(screen.getByTestId('folder-changes').textContent).toMatch(/\/music → \/data\/music: its tracks move with it/);

    await fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(updateLibraryFolders).toHaveBeenCalledWith([{ path: '/data/music', was: '/music' }])
    );
    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(pushToast).toHaveBeenCalledWith(expect.stringMatching(/12,000 tracks moved/));
    expect((await screen.findByTestId('library-folders')).textContent).toBe('/data/music');
  });

  test('a folder removed warns that its tracks will be marked missing', async () => {
    await renderSetting({
      saved: true,
      folders: [
        { path: '/music', present: true, tracks: 5 },
        { path: '/more', present: true, tracks: 1 }
      ]
    });
    await fireEvent.click(screen.getByRole('button', { name: 'Change' }));
    await fireEvent.click(screen.getByRole('button', { name: 'Remove folder 2' }));
    expect(screen.getByTestId('folder-changes').textContent).toMatch(
      /\/more will no longer be read; its 1 track is marked missing/
    );
  });

  test('a blank folder cannot be saved', async () => {
    await renderSetting();
    await fireEvent.click(screen.getByRole('button', { name: 'Change' }));
    await fireEvent.click(screen.getByRole('button', { name: 'Add folder' }));
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled();
    expect(screen.getByText(/Fill in or remove the empty folder/)).toBeInTheDocument();
  });
});
