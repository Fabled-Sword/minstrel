import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/svelte';
import StageBadge from './StageBadge.svelte';

// A stage at work or finished carries an icon; one waiting or skipped is a
// muted word alone.
describe('StageBadge', () => {
  it.each([
    ['in_progress', 'Processing', true],
    ['done', 'Done', true],
    ['pending', 'Pending', false],
    ['skipped', 'Skipped', false]
  ] as const)('%s reads %s', (state, label, icon) => {
    render(StageBadge, { props: { state } });
    expect(screen.getByText(label)).toBeInTheDocument();
    expect(!!document.querySelector('svg')).toBe(icon);
  });
});
