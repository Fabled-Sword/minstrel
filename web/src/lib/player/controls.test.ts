import { describe, expect, test } from 'vitest';
import { canSkipNext, canSkipPrev, repeatLabel, RESTART_THRESHOLD_SEC } from './controls';

const queue = ['a', 'b', 'c'];

describe('transport rules', () => {
  test('Previous is off only on the first track before the restart threshold', () => {
    expect(canSkipPrev({ index: 0, position: 0 })).toBe(false);
    expect(canSkipPrev({ index: 0, position: RESTART_THRESHOLD_SEC })).toBe(true);
    expect(canSkipPrev({ index: 1, position: 0 })).toBe(true);
  });

  test('Next is off at the end of the queue unless it wraps', () => {
    expect(canSkipNext({ index: 1, queue, repeat: 'off' })).toBe(true);
    expect(canSkipNext({ index: 2, queue, repeat: 'off' })).toBe(false);
    expect(canSkipNext({ index: 2, queue, repeat: 'all' })).toBe(true);
    // Repeat one repeats a track as it ends; an explicit Next at the end of
    // the queue stops, so the button is off as with repeat off.
    expect(canSkipNext({ index: 2, queue, repeat: 'one' })).toBe(false);
  });

  test('repeat labels name each mode', () => {
    expect(repeatLabel('off')).toBe('Repeat off');
    expect(repeatLabel('all')).toBe('Repeat all');
    expect(repeatLabel('one')).toBe('Repeat one');
  });
});
