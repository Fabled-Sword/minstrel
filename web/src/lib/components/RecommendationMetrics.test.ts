import { afterEach, describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/svelte';

// The card lives on Library › Your listening.

// Mutable holder so individual tests can inject populated metrics;
// vi.mock is hoisted, hence vi.hoisted for the shared reference.
const metricsMock = vi.hoisted(() => ({
  data: { window_days: 30, baseline: null, groups: [] } as unknown
}));

vi.mock('#lib/api/metrics.js', () => ({
  createRecommendationMetricsQuery: () => ({
    subscribe: (run: (v: unknown) => void) => {
      run({ isPending: false, isError: false, data: metricsMock.data });
      return () => {};
    }
  })
}));

import RecommendationMetrics from './RecommendationMetrics.svelte';

afterEach(() => {
  metricsMock.data = { window_days: 30, baseline: null, groups: [] };
});

describe('RecommendationMetrics (Library › Your listening)', () => {
  const metric = (key: string, label: string, over: Record<string, unknown> = {}) => ({
    key,
    label,
    plays: 30,
    skips: 3,
    skip_rate: 0.1,
    avg_completion: 0.9,
    low_confidence: false,
    ...over
  });

  test('breakdown rows are collapsed by default and expand on toggle', async () => {
    metricsMock.data = {
      window_days: 30,
      baseline: metric('manual', 'Manual library plays', { plays: 100 }),
      groups: [
        {
          intent: 'go_to',
          label: 'Go-to surfaces',
          surfaces: [
            metric('for_you', 'For You', {
              plays: 45,
              breakdown: [
                metric('for_you_taste', 'Taste picks'),
                metric('for_you_fresh', 'Fresh picks', {
                  plays: 10,
                  skip_rate: 0.4,
                  low_confidence: true
                }),
                metric('for_you_unattributed', 'Earlier plays', { plays: 5 })
              ]
            })
          ]
        }
      ]
    };
    render(RecommendationMetrics);
    const toggle = await screen.findByRole('button', { name: /for you/i });
    // Collapsed by default: every stamping mix now carries a breakdown,
    // so always-open sub-rows would swamp the surface-level view.
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    expect(screen.queryByText(/Taste picks/)).not.toBeInTheDocument();

    await fireEvent.click(toggle);
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByText(/Taste picks/)).toBeInTheDocument();
    expect(screen.getByText(/Fresh picks/)).toBeInTheDocument();
    expect(screen.getByText(/Earlier plays/)).toBeInTheDocument();

    await fireEvent.click(toggle);
    expect(screen.queryByText(/Taste picks/)).not.toBeInTheDocument();
  });

  // Deltas arrive from the server with a margin, and an indistinguishable one
  // is marked with "≈" and dimmed rather than coloured, so a -12 on 59 plays
  // does not look as solid as a -6 on 400.
  test('a delta smaller than its margin is marked as indistinguishable', async () => {
    metricsMock.data = {
      window_days: 30,
      baseline: metric('manual', 'Manual library plays', { plays: 400, skip_rate: 0.27 }),
      groups: [
        {
          intent: 'discovery',
          label: 'Discovery mixes',
          surfaces: [
            metric('discover', 'Discover', {
              plays: 59,
              skip_rate: 0.153,
              // 13.3pp gap, but the margin at n=59 is wider than the gap.
              skip_delta: { delta_pp: -13.3, margin_pp: 14.5, distinguishable: false },
              completion_delta: { delta_pp: 28.0, margin_pp: 12.1, distinguishable: true }
            })
          ]
        }
      ]
    };
    render(RecommendationMetrics);
    await waitFor(() => expect(screen.getByText('Discover')).toBeInTheDocument());

    // Targeted by test id rather than text: the legend below the table also
    // contains a "≈", so matching on the glyph finds the explanation instead of
    // the delta. (It did, on the first attempt at this test.)
    const skip = screen.getByTestId('skip-delta-discover');
    expect(skip).toHaveTextContent('≈-13');
    expect(skip).toHaveAttribute('title', expect.stringContaining('not distinguishable from zero'));
    // It must NOT be coloured as a real regression/improvement.
    expect(skip.className).toContain('opacity-60');

    // The completion delta clears its margin, so it renders plainly.
    const completion = screen.getByTestId('completion-delta-discover');
    expect(completion).toHaveTextContent('+28');
    expect(completion.className).not.toContain('opacity-60');

    // And the legend explains the glyph rather than leaving it a mystery.
    expect(screen.getByText(/smaller than its own margin of error/i)).toBeInTheDocument();
  });

  // A delta is omitted entirely when the samples are too thin for a margin to
  // mean anything — the server decides that, and the cell must simply show the
  // rate rather than a bare "0".
  test('a surface with no delta shows its rate and nothing else', async () => {
    metricsMock.data = {
      window_days: 30,
      baseline: metric('manual', 'Manual library plays', { plays: 400 }),
      groups: [
        {
          intent: 'go_to',
          label: 'Go-to surfaces',
          surfaces: [metric('radio', 'Radio', { plays: 1, skip_rate: 0 })]
        }
      ]
    };
    render(RecommendationMetrics);
    await waitFor(() => expect(screen.getByText('Radio')).toBeInTheDocument());
    expect(screen.queryByTestId('skip-delta-radio')).not.toBeInTheDocument();
    expect(screen.queryByTestId('completion-delta-radio')).not.toBeInTheDocument();
  });

  test('surfaces without a breakdown render no toggle and no sub-rows', async () => {
    metricsMock.data = {
      window_days: 30,
      baseline: null,
      groups: [
        {
          intent: 'go_to',
          label: 'Go-to surfaces',
          surfaces: [metric('radio', 'Radio')]
        }
      ]
    };
    render(RecommendationMetrics);
    await waitFor(() => expect(screen.getByText('Radio')).toBeInTheDocument());
    expect(screen.queryByRole('button', { name: /radio/i })).not.toBeInTheDocument();
    expect(screen.queryByText(/Taste picks/)).not.toBeInTheDocument();
  });
});
