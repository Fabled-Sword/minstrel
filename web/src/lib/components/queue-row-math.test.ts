import { describe, it, expect } from 'vitest';
import { offsetToDelta } from './queue-row-math';

// A drag moves a row by the whole rows it crosses, counting half a row or
// more as one. A row of no height moves nothing.
describe('offsetToDelta', () => {
  it.each([
    [0, 64, 0],
    [64, 64, 1],
    [31, 64, 0],
    [32, 64, 1],
    [56, 56, 1],
    [28, 56, 1],
    [192, 64, 3],
    [-64, 64, -1],
    [-32, 64, 0], // Math.round(-0.5) is 0
    [-128, 64, -2],
    [100, 0, 0],
    [100, -1, 0]
  ])('%spx on %spx rows → %s', (offset, rowHeight, want) => {
    expect(offsetToDelta(offset, rowHeight)).toBe(want);
  });
});
