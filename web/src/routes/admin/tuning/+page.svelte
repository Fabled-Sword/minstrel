<script lang="ts">
  import { pageTitle } from '#lib/branding.js';
  import {
    getTuning,
    patchTuning,
    resetTuning,
    getTrends,
    type TuningScope,
    type WeightProfileScope,
    type TuningSnapshot,
    type WeightProfile,
    type TasteTuning,
    type TrendsResponse,
    type TrendSeries,
    type TrendMarker
  } from '#lib/api/tuning.js';
  import { errMessage } from '#lib/api/errors.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';
  import SettingsGroup from '#lib/components/settings/SettingsGroup.svelte';
  import SettingRow from '#lib/components/settings/SettingRow.svelte';

  // The defaults-discovery lab: DB-backed scoring-weight profiles +
  // taste-build knobs with live effect. This card exists to FIND good
  // values — found-good values get baked into shipped defaults, so nobody
  // needs it to get good recommendations.

  const weightFields: { key: keyof WeightProfile; label: string; hint: string }[] = [
    { key: 'base_weight',       label: 'Base weight',       hint: 'Floor score every candidate starts from.' },
    { key: 'like_boost',        label: 'Like boost',        hint: 'Added when the track is liked.' },
    { key: 'recency_weight',    label: 'Recency weight',    hint: 'Rewards tracks not played in the last 30 days.' },
    { key: 'skip_penalty',      label: 'Skip penalty',      hint: 'Subtracts the share of plays skipped.' },
    { key: 'jitter_magnitude',  label: 'Jitter',            hint: 'Random shuffle among near-ties.' },
    { key: 'context_weight',    label: 'Context weight',    hint: 'Fit with the current listening session.' },
    { key: 'similarity_weight', label: 'Similarity weight', hint: 'Likeness to the seed.' },
    { key: 'taste_weight',      label: 'Taste weight',      hint: 'Fit with the learned taste profile.' },
    { key: 'context_time_weight', label: 'Time-of-day weight', hint: "Fit with when you usually play the artist. 0 ignores it." }
  ];

  const tasteFields: { key: keyof TasteTuning; label: string; hint: string }[] = [
    { key: 'half_life_days',       label: 'Half-life (days)', hint: "A play's influence halves every this many days." },
    { key: 'engagement_hard_skip', label: 'Hard-skip point',  hint: 'Played this little or less reads as a dislike.' },
    { key: 'engagement_neutral',   label: 'Neutral point',    hint: 'Played this far reads as neither.' },
    { key: 'engagement_full',      label: 'Full point',       hint: 'Played this far or more reads as a like.' },
    { key: 'enriched_tag_scale',   label: 'Enriched tag weight', hint: 'Style and mood tags against the file genre. 0 is genre only.' },
    { key: 'era_scale',            label: 'Era weight', hint: 'How much the decade counts. 0 ignores it.' },
    { key: 'mood_scale',           label: 'Mood weight', hint: 'How much the mood counts. 0 ignores it.' }
  ];

  const profileScopes: { scope: WeightProfileScope; label: string; blurb: string }[] = [
    { scope: 'radio', label: 'Radio', blurb: 'Listening that starts from a seed.' },
    { scope: 'daily_mix', label: 'Daily mixes', blurb: 'For You, the discovery mixes and "You might like".' },
    {
      scope: 'songs_like',
      label: 'Songs like…',
      blurb: 'Everything should sound like the seed; likeness leads on purpose.'
    }
  ];

  let snapshot = $state<TuningSnapshot | null>(null);
  let loadFailed = $state(false);
  // Editable copies, string-typed for the inputs; parsed on save.
  let form = $state<Record<string, Record<string, string>>>({});
  let saving = $state<TuningScope | null>(null);

  function fillForm(snap: TuningSnapshot) {
    const f: Record<string, Record<string, string>> = {
      radio: {},
      daily_mix: {},
      songs_like: {},
      taste: {}
    };
    for (const p of profileScopes.map((s) => s.scope)) {
      for (const { key } of weightFields) f[p][key] = String(snap.profiles[p][key]);
    }
    for (const { key } of tasteFields) f.taste[key] = String(snap.taste[key]);
    form = f;
  }

  function loadTuning() {
    loadFailed = false;
    getTuning()
      .then((snap) => {
        fillForm(snap);
        snapshot = snap;
      })
      .catch(() => {
        loadFailed = true;
      });
  }
  $effect(loadTuning);

  // A knob deviates when its CURRENT SAVED value differs from shipped;
  // the dot marks where this install has drifted from defaults.
  function deviates(scope: TuningScope, key: string): boolean {
    if (!snapshot) return false;
    if (scope === 'taste') {
      return snapshot.taste[key as keyof TasteTuning] !== snapshot.shipped.taste[key as keyof TasteTuning];
    }
    return (
      snapshot.profiles[scope][key as keyof WeightProfile] !==
      snapshot.shipped.profiles[scope][key as keyof WeightProfile]
    );
  }

  function currentValue(scope: TuningScope, key: string): number {
    if (!snapshot) return 0;
    if (scope === 'taste') return snapshot.taste[key as keyof TasteTuning];
    return snapshot.profiles[scope][key as keyof WeightProfile];
  }

  async function save(scope: TuningScope) {
    if (!snapshot) return;
    const values: Record<string, number> = {};
    for (const [key, raw] of Object.entries(form[scope] ?? {})) {
      const v = Number(raw);
      if (!Number.isFinite(v)) {
        pushToast(`${key} is not a number.`, 'error');
        return;
      }
      if (v !== currentValue(scope, key)) values[key] = v;
    }
    if (Object.keys(values).length === 0) {
      pushToast('Nothing changed.');
      return;
    }
    saving = scope;
    try {
      snapshot = await patchTuning(scope, values);
      fillForm(snapshot);
      pushToast('Saved — takes effect on the next scoring pass.');
    } catch (e: unknown) {
      pushToast(`Save failed: ${errMessage(e)}`, 'error');
    } finally {
      saving = null;
    }
  }

  async function reset(scope: TuningScope) {
    saving = scope;
    try {
      snapshot = await resetTuning(scope);
      fillForm(snapshot);
      pushToast('Reset to shipped defaults.');
    } catch (e: unknown) {
      pushToast(`Reset failed: ${errMessage(e)}`, 'error');
    } finally {
      saving = null;
    }
  }

  // Trends: weekly skip-rate sparklines per surface with
  // knob-turn markers — the verify half of the tune→verify loop.

  let trends = $state<TrendsResponse | null>(null);
  let trendsFailed = $state(false);

  function loadTrends() {
    trendsFailed = false;
    getTrends()
      .then((t) => {
        trends = t;
      })
      .catch(() => {
        trendsFailed = true;
      });
  }
  $effect(loadTrends);

  const SPARK_W = 220;
  const SPARK_H = 36;
  // Room left of the plot for the y axis's 0% and 100%.
  const GUTTER = 30;
  const TREND_LOW_VOLUME = 20;

  // The week axis is the sorted union of every series' buckets, so all
  // sparklines and markers share one x scale.
  const weekAxis = $derived.by(() => {
    if (!trends) return [] as string[];
    const set = new Set<string>();
    for (const s of trends.series) for (const p of s.points) set.add(p.week_start);
    return [...set].sort();
  });

  function xFor(week: string): number {
    const i = weekAxis.indexOf(week);
    if (i < 0 || weekAxis.length < 2) return 0;
    return (i / (weekAxis.length - 1)) * SPARK_W;
  }

  // Polyline of the series' weekly skip rate on a fixed [0,1] y-scale
  // (higher = worse, drawn upward) so rows are visually comparable.
  function sparkPoints(s: TrendSeries): string {
    return s.points
      .map((p) => `${xFor(p.week_start).toFixed(1)},${(SPARK_H - p.skip_rate * SPARK_H).toFixed(1)}`)
      .join(' ');
  }

  // A marker lands on the latest axis week that starts at/before it.
  function markerX(m: TrendMarker): number {
    const day = m.changed_at.slice(0, 10);
    let idx = -1;
    for (let i = 0; i < weekAxis.length; i++) {
      if (weekAxis[i] <= day) idx = i;
    }
    if (idx < 0 || weekAxis.length < 2) return 0;
    return (idx / (weekAxis.length - 1)) * SPARK_W;
  }

  function windowTasteHitRate(s: TrendSeries): number {
    let plays = 0;
    let hits = 0;
    for (const p of s.points) {
      plays += p.plays;
      hits += p.taste_hit_rate * p.plays;
    }
    return plays > 0 ? hits / plays : 0;
  }

  // The "latest" columns are ONE WEEK while the Plays column is the whole
  // window, which is a trap: a 40% skip rate off 17 plays beside a
  // four-figure Plays total reads as a solid signal, and it isn't. So the
  // week's own play count comes back with the rates and is rendered beside
  // them.
  function latest(s: TrendSeries): { skip: number; completion: number; plays: number } {
    const last = s.points[s.points.length - 1];
    return last
      ? { skip: last.skip_rate, completion: last.avg_completion, plays: last.plays }
      : { skip: 0, completion: 0, plays: 0 };
  }

  const button =
    'rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50';
  const primary = 'rounded-md bg-action-primary px-3 py-1.5 text-sm text-action-fg disabled:opacity-50';

  function pct(v: number): string {
    return `${(v * 100).toFixed(0)}%`;
  }

  function markerSummary(m: TrendMarker): string {
    const when = m.changed_at.slice(0, 10);
    if (m.action === 'reset') return `${when} — ${m.scope} reset to defaults`;
    const fields = (m.changes ?? []).map((c) => `${c.field} ${c.old}→${c.new}`).join(', ');
    return `${when} — ${m.scope}: ${fields}`;
  }
</script>

<svelte:head><title>{pageTitle('Admin · Tuning')}</title></svelte:head>

<h2 class="sr-only">Tuning</h2>

{#snippet knobs(scope: TuningScope, title: string, hint: string, fields: { key: string; label: string; hint: string }[], step: (key: string) => string, shipped: (key: string) => number)}
  <SettingsGroup {title} {hint}>
    {#each fields as f (f.key)}
      <SettingRow label={f.label} for="{scope}-{f.key}" hint={f.hint}>
        {#if deviates(scope, f.key)}
          <span
            class="inline-block h-1.5 w-1.5 rounded-full bg-accent"
            title="Deviates from the shipped default ({shipped(f.key)})"
          ><span class="sr-only">Changed from the default, {shipped(f.key)}</span></span>
        {/if}
        <input
          id="{scope}-{f.key}"
          type="number"
          step={step(f.key)}
          bind:value={form[scope][f.key]}
          class="w-24 rounded-md border border-border bg-background px-2 py-1.5 text-right text-sm tabular-nums"
        />
      </SettingRow>
    {/each}
    <div class="flex flex-wrap gap-2 px-4 py-3">
      <button type="button" disabled={saving !== null} onclick={() => save(scope)} class={primary}>
        Save {title.toLowerCase()}
      </button>
      <button
        type="button"
        disabled={saving !== null}
        onclick={() => reset(scope)}
        aria-label="Reset {title} to defaults"
        class={button}
      >
        Reset to defaults
      </button>
    </div>
  </SettingsGroup>
{/snippet}

<div class="space-y-6">
  <p class="text-sm text-text-secondary">
    Scoring knobs that apply live, each change recorded against the trends below. A dot marks one
    changed from the shipped default.
  </p>

  {#if loadFailed}
    <p class="text-sm text-error-fg" data-testid="tuning-error">
      Couldn't load the tuning settings.
      <button type="button" class="underline hover:no-underline" onclick={loadTuning}>Try again</button>
    </p>
  {:else if !snapshot}
    <p class="text-sm text-text-secondary">Loading…</p>
  {:else}
    {@const snap = snapshot}
    <div class="grid items-start gap-6 xl:grid-cols-2">
      {#each profileScopes as p (p.scope)}
        {@render knobs(p.scope, p.label, p.blurb, weightFields, () => '0.1', (k) => snap.shipped.profiles[p.scope][k as keyof WeightProfile])}
      {/each}
      {@render knobs(
        'taste',
        'Taste profile build',
        'How plays become the taste profile. Keep dislike < neither < like.',
        tasteFields,
        (k) => (k === 'half_life_days' ? '1' : '0.05'),
        (k) => snap.shipped.taste[k as keyof TasteTuning]
      )}
    </div>
  {/if}

  <!-- Weekly trends: the verify half. Sparklines share one week
       axis and a fixed 0–100% skip-rate axis; dashed ticks mark knob turns,
       so cause and effect read off the chart. -->
  <SettingsGroup
    title="Weekly trends"
    hint="Skip rate per surface, all listeners. Last-week columns carry that week's play count."
  >
    <div class="overflow-x-auto px-4 py-3">
      {#if trendsFailed}
        <p class="text-sm text-error-fg" data-testid="trends-error">
          Couldn't load trends.
          <button type="button" class="underline hover:no-underline" onclick={loadTrends}>Try again</button>
        </p>
      {:else if !trends}
        <p class="text-sm text-text-secondary">Loading…</p>
      {:else if trends.series.length === 0}
        <p class="text-sm text-text-secondary">No plays recorded yet; trends appear once listening accumulates.</p>
      {:else}
        {@const t = trends}
        <table class="w-full text-sm">
          <thead>
            <tr class="text-left text-text-secondary">
              <th class="py-1 font-medium">Surface</th>
              <th class="py-1 font-medium">Skip rate, last {t.weeks} weeks</th>
              <th class="py-1 text-right font-medium">Plays<span class="font-normal text-xs"> (window)</span></th>
              <th class="py-1 text-right font-medium">Skip<span class="font-normal text-xs"> (last wk)</span></th>
              <th class="py-1 text-right font-medium">Completion<span class="font-normal text-xs"> (last wk)</span></th>
              <th class="py-1 text-right font-medium">Taste hit<span class="font-normal text-xs"> (window)</span></th>
            </tr>
          </thead>
          <tbody>
            {#each t.series as s (s.key)}
              <tr
                class="border-t border-border"
                class:opacity-60={s.plays < TREND_LOW_VOLUME}
                title={s.plays < TREND_LOW_VOLUME
                  ? 'Fewer than 20 plays in the window — treat as anecdote, not signal.'
                  : undefined}
              >
                <td class="py-1.5 pr-2">{s.label}</td>
                <td class="py-1.5">
                  <svg
                    width={SPARK_W + GUTTER}
                    height={SPARK_H}
                    viewBox="0 0 {SPARK_W + GUTTER} {SPARK_H}"
                    role="img"
                    aria-label="{s.label} weekly skip rate, 0 to 100%"
                    data-testid="sparkline-{s.key}"
                  >
                    <text x={GUTTER - 4} y="7" text-anchor="end" font-size="8" fill="currentColor" opacity="0.6">100%</text>
                    <text x={GUTTER - 4} y={SPARK_H - 1} text-anchor="end" font-size="8" fill="currentColor" opacity="0.6">0%</text>
                    <g transform="translate({GUTTER},0)">
                      <line x1="0" y1={SPARK_H - 0.5} x2={SPARK_W} y2={SPARK_H - 0.5} stroke="currentColor" opacity="0.15" />
                      <line x1="0" y1="0.5" x2={SPARK_W} y2="0.5" stroke="currentColor" opacity="0.08" />
                      {#each t.markers as m, i (i)}
                        <line
                          x1={markerX(m)} y1="0" x2={markerX(m)} y2={SPARK_H}
                          stroke="currentColor" opacity="0.35" stroke-dasharray="2,2"
                        >
                          <title>{markerSummary(m)}</title>
                        </line>
                      {/each}
                      {#if s.points.length > 1}
                        <polyline class="text-accent-fg" points={sparkPoints(s)} fill="none" stroke="currentColor" stroke-width="1.5" />
                      {:else if s.points.length === 1}
                        <circle
                          class="text-accent-fg"
                          cx={xFor(s.points[0].week_start)}
                          cy={SPARK_H - s.points[0].skip_rate * SPARK_H}
                          r="2"
                          fill="currentColor"
                        />
                      {/if}
                    </g>
                  </svg>
                </td>
                <td class="py-1.5 text-right tabular-nums">{s.plays}</td>
                <td class="py-1.5 text-right tabular-nums">
                  {pct(latest(s).skip)}
                  <span class="text-xs text-text-secondary">/{latest(s).plays}</span>
                </td>
                <td class="py-1.5 text-right tabular-nums">{pct(latest(s).completion)}</td>
                <td class="py-1.5 text-right tabular-nums">{pct(windowTasteHitRate(s))}</td>
              </tr>
            {/each}
          </tbody>
        </table>
        {#if t.markers.length > 0}
          <div class="mt-3 space-y-1">
            <h3 class="text-sm font-medium">Tuning changes in this window</h3>
            <ul class="space-y-0.5 text-xs text-text-secondary">
              {#each t.markers as m, i (i)}
                <li>{markerSummary(m)}</li>
              {/each}
            </ul>
          </div>
        {/if}
      {/if}
    </div>
  </SettingsGroup>
</div>
