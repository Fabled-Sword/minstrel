import { describe, expect, test, vi, beforeEach } from 'vitest';

vi.mock('./client', () => ({
  api: { post: vi.fn() }
}));

import { flagTrack } from './quarantine';
import { api } from './client';

beforeEach(() => {
  vi.clearAllMocks();
});

// Notes go only when the listener wrote some: an empty string is the same as
// none, so the server never stores a blank note.
describe('flagTrack', () => {
  test.each([
    ['no notes', undefined, { track_id: 't1', reason: 'bad_rip' }],
    ['empty notes', '', { track_id: 't1', reason: 'bad_rip' }],
    ['written notes', 'same as t0', { track_id: 't1', reason: 'bad_rip', notes: 'same as t0' }]
  ])('%s', async (_label, notes, body) => {
    (api.post as ReturnType<typeof vi.fn>).mockResolvedValueOnce({});
    await flagTrack({ track_id: 't1', reason: 'bad_rip', notes });
    expect(api.post).toHaveBeenCalledWith('/api/quarantine', body);
    expect((api.post as ReturnType<typeof vi.fn>).mock.calls[0][1]).toStrictEqual(body);
  });
});
