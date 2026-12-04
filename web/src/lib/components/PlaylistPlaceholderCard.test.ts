import { describe, test, expect } from 'vitest';
import { render, screen } from '@testing-library/svelte';
import PlaylistPlaceholderCard from './PlaylistPlaceholderCard.svelte';

// A placeholder names the mix and says why it is not there yet. It pulses
// while the mix is still coming, and not once it has failed or needs more
// listening.
describe('PlaylistPlaceholderCard', () => {
  test.each([
    ['pending', undefined, /within 24h/i, true],
    ['building', 'building', /Building your daily mix/i, true],
    ['failed', 'failed', /Couldn.t build this mix/i, false],
    ['seed-needed', 'seed-needed', /Listen to more variety/i, false]
  ] as const)('%s', (shown, variant, copy, pulses) => {
    const { container } = render(PlaylistPlaceholderCard, { props: { label: 'For You', variant } });
    expect(screen.getByText('For You')).toBeInTheDocument();
    expect(screen.getByText(copy)).toBeInTheDocument();
    const cover = container.querySelector(`[data-variant="${shown}"] .aspect-square`);
    expect(cover).not.toBeNull();
    expect(/animate-pulse/.test(cover!.className)).toBe(pulses);
  });
});
