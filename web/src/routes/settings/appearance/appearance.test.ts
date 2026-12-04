import { beforeEach, describe, expect, test } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/svelte';

import AppearancePage from './+page.svelte';

beforeEach(() => {
  globalThis.localStorage.clear();
  document.documentElement.removeAttribute('data-theme');
});

describe('Settings › Appearance', () => {
  test('the theme is one choice of three', () => {
    render(AppearancePage);
    expect(screen.getByRole('radiogroup', { name: 'Theme' })).toBeInTheDocument();
    expect(screen.getAllByRole('radio').map((r) => r.parentElement?.textContent?.trim())).toEqual(['Dark', 'Light', 'System']);
  });

  test.each([
    ['Light', 'light'],
    ['Dark', 'dark']
  ])('choosing %s stores it and sets data-theme', async (name, value) => {
    render(AppearancePage);
    await fireEvent.click(screen.getByRole('radio', { name }));
    expect(localStorage.getItem('minstrel:theme')).toBe(value);
    expect(document.documentElement.getAttribute('data-theme')).toBe(value);
  });
});
