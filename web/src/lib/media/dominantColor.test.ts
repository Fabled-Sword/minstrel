import { describe, expect, test } from 'vitest';
import { dominantOf } from './dominantColor';

// Pixels as RGBA, n of each colour.
function pixels(...runs: [number, number, number, number][]): Uint8ClampedArray {
  const out: number[] = [];
  for (const [r, g, b, n] of runs) for (let i = 0; i < n; i++) out.push(r, g, b, 255);
  return new Uint8ClampedArray(out);
}

const near = (got: { r: number; g: number; b: number } | null, r: number, g: number, b: number) =>
  !!got && Math.abs(got.r - r) <= 8 && Math.abs(got.g - g) <= 8 && Math.abs(got.b - b) <= 8;

describe('dominantOf', () => {
  test('the colour covering the most of the cover wins, not a small bright accent', () => {
    const got = dominantOf(pixels([40, 70, 140, 700], [250, 20, 60, 100], [30, 160, 60, 200]));
    expect(near(got, 40, 70, 140)).toBe(true);
  });

  test('is not the mean: two halves of different colours give one of them', () => {
    const got = dominantOf(pixels([200, 40, 40, 520], [40, 40, 200, 480]));
    expect(near(got, 200, 40, 40)).toBe(true);
  });

  test('near black and near white are passed over, as Palette does', () => {
    const got = dominantOf(pixels([0, 0, 0, 800], [255, 255, 255, 600], [60, 120, 90, 100]));
    expect(near(got, 60, 120, 90)).toBe(true);
  });

  test('a cover of nothing but black and white has no colour', () => {
    expect(dominantOf(pixels([0, 0, 0, 500], [255, 255, 255, 500]))).toBeNull();
  });

  test('transparent pixels are not counted', () => {
    const data = pixels([40, 70, 140, 100], [200, 40, 40, 300]);
    for (let i = 100 * 4; i < data.length; i += 4) data[i + 3] = 0;
    expect(near(dominantOf(data), 40, 70, 140)).toBe(true);
  });
});
