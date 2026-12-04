import { describe, expect, test } from 'vitest';
import { render, fireEvent } from '@testing-library/svelte';
import Cover from './Cover.svelte';

describe('Cover', () => {
  test('a track row with no cover shows the track icon, not an image', () => {
    const { container } = render(Cover, { props: { src: undefined, fallback: 'track' } });
    expect(container.querySelector('img')).toBeNull();
    expect(container.querySelector('svg')).not.toBeNull();
  });

  test('a track cover that fails to load gives way to the track icon', async () => {
    const { container } = render(Cover, { props: { src: '/api/albums/a1/cover', fallback: 'track' } });
    const img = container.querySelector('img');
    expect(img).not.toBeNull();
    await fireEvent.error(img!);
    expect(container.querySelector('img')).toBeNull();
    expect(container.querySelector('svg')).not.toBeNull();
  });

  test('an image cover that fails to load shows the placeholder cover', async () => {
    const { container } = render(Cover, { props: { src: '/api/albums/a1/cover' } });
    await fireEvent.error(container.querySelector('img')!);
    expect(container.querySelector('img')!.getAttribute('src')).not.toBe('/api/albums/a1/cover');
  });
});
