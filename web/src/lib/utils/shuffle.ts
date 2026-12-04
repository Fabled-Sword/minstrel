/**
 * A shuffled copy of `items` (Fisher–Yates). The input is not touched.
 *
 * The one copy for every Shuffle control: the album and playlist headers
 * and the artist card's play button.
 */
export function shuffled<T>(items: readonly T[]): T[] {
  const arr = items.slice();
  for (let i = arr.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [arr[i], arr[j]] = [arr[j], arr[i]];
  }
  return arr;
}
