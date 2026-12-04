import { describe, it, expect } from 'vitest';
import { getNextPageParam, type HistoryResponse } from './history';

describe('history paging', () => {
  // The server says whether more remain; the next offset is one page on.
  it('asks for the next page only while the server has more', () => {
    const more: HistoryResponse = { events: [], has_more: true };
    const done: HistoryResponse = { events: [], has_more: false };
    expect(getNextPageParam(more, [], 0)).toBe(50);
    expect(getNextPageParam(more, [], 50)).toBe(100);
    expect(getNextPageParam(done, [], 50)).toBeUndefined();
  });
});
