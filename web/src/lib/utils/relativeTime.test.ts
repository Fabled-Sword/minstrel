import { afterEach, describe, expect, test, vi } from 'vitest';
import { relativeTime, timeUntil } from './relativeTime';

// Fixed "now" so the thresholds are exercised deterministically rather than
// against the wall clock, which would make the minute boundary flaky.
const NOW = new Date('2026-08-16T12:00:00Z');

function ago(ms: number): string {
  return new Date(NOW.getTime() - ms).toISOString();
}

afterEach(() => vi.useRealTimers());

describe('relativeTime', () => {
  test.each([
    ['under a minute', 30 * 1_000, 'just now'],
    ['exactly a minute', 60 * 1_000, '1m ago'],
    ['minutes', 42 * 60 * 1_000, '42m ago'],
    ['exactly an hour', 3_600_000, '1h ago'],
    ['hours', 5 * 3_600_000, '5h ago'],
    ['exactly a day', 24 * 3_600_000, '1d ago'],
    ['days', 9 * 24 * 3_600_000, '9d ago']
  ])('%s', (_label, delta, expected) => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
    expect(relativeTime(ago(delta))).toBe(expected);
  });

  // The unit steps down at each boundary rather than compounding, so 25
  // hours is "1d ago" and never "1d 1h ago".
  test('reports only the largest whole unit', () => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
    expect(relativeTime(ago(25 * 3_600_000))).toBe('1d ago');
    expect(relativeTime(ago(90 * 60 * 1_000))).toBe('1h ago');
  });

  // A clock skewed behind the server produces a future timestamp; it must
  // degrade to "just now" rather than rendering a negative age.
  test('a future timestamp reads as just now', () => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
    expect(relativeTime(new Date(NOW.getTime() + 60_000).toISOString())).toBe('just now');
  });
});

describe('timeUntil', () => {
  test.each([
    ['minutes out', 42 * 60 * 1_000, 'in 42m'],
    ['exactly an hour', 3_600_000, 'in 1h'],
    ['hours out', 5 * 3_600_000, 'in 5h'],
    ['exactly a day', 24 * 3_600_000, 'in 1d'],
    ['days out', 6 * 24 * 3_600_000, 'in 6d']
  ])('%s', (_label, delta, expected) => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
    expect(timeUntil(new Date(NOW.getTime() + delta).toISOString())).toBe(expected);
  });

  // Flooring would render a 4h-away attempt as "in 3h", sending an admin
  // back an hour early.
  test('rounds rather than floors, so nearly-4h reads as 4h', () => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
    const almost4h = new Date(NOW.getTime() + 4 * 3_600_000 - 2_000).toISOString();
    expect(timeUntil(almost4h)).toBe('in 4h');
  });

  // A due-or-overdue attempt is the sweeper's next tick away, not "3h ago" —
  // an admin wants to know it is imminent, not how late it is.
  test('a moment already passed reads as imminent', () => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
    expect(timeUntil(ago(3 * 3_600_000))).toBe('any moment');
  });

  test('under a minute reads as imminent', () => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
    expect(timeUntil(new Date(NOW.getTime() + 30_000).toISOString())).toBe('any moment');
  });

  // The pair must not converge: relativeTime collapses a future timestamp to
  // "just now", which is right for clock skew on a past event and wrong for a
  // scheduled one. That difference is why both exist.
  test('the two formatters disagree about the future, deliberately', () => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
    const soon = new Date(NOW.getTime() + 4 * 3_600_000).toISOString();
    expect(relativeTime(soon)).toBe('just now');
    expect(timeUntil(soon)).toBe('in 4h');
  });
});
