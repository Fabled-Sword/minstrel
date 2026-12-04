import { describe, expect, test } from 'vitest';
import { render, screen } from '@testing-library/svelte';
import { createRawSnippet } from 'svelte';
import SettingsColumns from './SettingsColumns.svelte';

const snip = (id: string) => createRawSnippet(() => ({ render: () => `<section data-testid="${id}"></section>` }));

describe('SettingsColumns', () => {
  test('main and side are two columns that sit side by side on a wide screen', () => {
    render(SettingsColumns, { main: snip('main'), side: snip('side') });
    const grid = screen.getByTestId('main').parentElement!.parentElement!;
    expect(grid.className).toMatch(/xl:grid-cols-2/);
    expect(grid.children).toHaveLength(2);
    expect(screen.getByTestId('side').parentElement!.parentElement).toBe(grid);
  });

  test('with only main, the groups keep to one column', () => {
    render(SettingsColumns, { main: snip('only') });
    expect(screen.getByTestId('only').parentElement!.parentElement!.children).toHaveLength(1);
  });
});
