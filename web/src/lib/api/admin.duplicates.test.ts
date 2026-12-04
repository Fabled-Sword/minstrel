import { describe, it, expect, vi, beforeEach } from 'vitest';
import { dismissDuplicateGroup, duplicatesNextOffset } from './admin';
import type { AdminDuplicatesResponse } from './types';

vi.mock('./client', () => ({
  api: { get: vi.fn(), post: vi.fn() }
}));

import { api } from './client';

describe('admin duplicates API', () => {
  beforeEach(() => vi.clearAllMocks());

  // A group id is the server's own string and may carry a slash; it must stay
  // one path segment.
  it('escapes the group id in the path', async () => {
    (api.post as unknown as ReturnType<typeof vi.fn>).mockResolvedValueOnce(undefined);
    await dismissDuplicateGroup('g/1');
    expect(api.post).toHaveBeenCalledWith('/api/admin/library/duplicates/g%2F1/dismiss', {});
  });

  // The next offset counts groups, and stops at the total or on an empty page.
  it('duplicatesNextOffset pages by groups', () => {
    const page = (offset: number, n: number, total: number) =>
      ({ offset, total, groups: Array.from({ length: n }, () => ({})) }) as unknown as AdminDuplicatesResponse;
    expect(duplicatesNextOffset(page(0, 25, 60))).toBe(25);
    expect(duplicatesNextOffset(page(50, 10, 60))).toBeUndefined();
    expect(duplicatesNextOffset(page(25, 0, 60))).toBeUndefined();
  });
});
