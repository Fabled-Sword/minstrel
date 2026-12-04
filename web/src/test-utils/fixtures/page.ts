import type { Page } from '#lib/api/types.js';

/** A Page<T> envelope, as the server sends a paged list. */
export function page<T>(items: T[], total: number, offset = 0, limit = 50): Page<T> {
  return { items, total, offset, limit };
}
