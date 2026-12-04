import { describe, expect, test } from 'vitest';
import { formatDuration } from './duration';

describe('formatDuration', () => {
  test.each([
    [0, '0:00'],
    [5, '0:05'],
    [42, '0:42'],
    [242, '4:02'],
    [600, '10:00'],
    [3600, '1:00:00'],
    [3723, '1:02:03'],
    [36000, '10:00:00'],
    [61.9, '1:01'], // fractions floor
    [-1, '0:00'], // negatives clamp
    [-100, '0:00']
  ])('%s s → %s', (sec, want) => {
    expect(formatDuration(sec)).toBe(want);
  });
});
