import { describe, it, expect } from 'vitest';
import { pageGetNextPageParam } from './paging';
import type { Page } from './types';

// The next offset is where this page ended, until that reaches the total.
describe('pageGetNextPageParam', () => {
  it.each([
    ['more remain', 0, 5, 12, 5],
    ['more remain after an earlier offset', 50, 3, 100, 53],
    ['this page reaches the total', 7, 3, 10, undefined],
    ['an empty last page at the total', 10, 0, 10, undefined],
    ['a page that overshoots the total', 9, 3, 10, undefined]
  ])('%s', (_label, offset, n, total, want) => {
    const page: Page<number> = { items: Array.from({ length: n }, (_, i) => i), offset, total, limit: 50 };
    expect(pageGetNextPageParam<number>()(page)).toBe(want);
  });
});
