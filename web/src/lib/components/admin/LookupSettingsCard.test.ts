import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/svelte';

vi.mock('#lib/api/admin.js', () => ({
  getLookupSettings: vi.fn(),
  updateLookupSettings: vi.fn()
}));
vi.mock('#lib/stores/toast.svelte.js', () => ({ pushToast: vi.fn() }));

import LookupSettingsCard from './LookupSettingsCard.svelte';
import { getLookupSettings, updateLookupSettings } from '#lib/api/admin.js';
import { pushToast } from '#lib/stores/toast.svelte.js';

const bothOn = { listenbrainz_similarity: true, musicbrainz_track_lists: true };

afterEach(() => vi.clearAllMocks());

describe('LookupSettingsCard', () => {
  test('shows both lookups on, and saves a switch as it is flipped', async () => {
    vi.mocked(getLookupSettings).mockResolvedValue(bothOn);
    vi.mocked(updateLookupSettings).mockImplementation(async (s) => s);
    render(LookupSettingsCard);

    const lb = await screen.findByRole('switch', { name: /listenbrainz similar songs/i });
    const mb = screen.getByRole('switch', { name: /musicbrainz track lists/i });
    expect(lb).toBeChecked();
    expect(mb).toBeChecked();

    await fireEvent.click(lb);
    await waitFor(() =>
      expect(updateLookupSettings).toHaveBeenCalledWith({
        listenbrainz_similarity: false,
        musicbrainz_track_lists: true
      })
    );
    await waitFor(() => expect(lb).not.toBeChecked());
    expect(mb).toBeChecked();
  });

  test('a failed save puts the switch back and says so', async () => {
    vi.mocked(getLookupSettings).mockResolvedValue(bothOn);
    vi.mocked(updateLookupSettings).mockRejectedValue(new Error('offline'));
    render(LookupSettingsCard);

    const mb = await screen.findByRole('switch', { name: /musicbrainz track lists/i });
    await fireEvent.click(mb);
    await waitFor(() => expect(pushToast).toHaveBeenCalled());
    expect(mb).toBeChecked();
  });
});
