<script lang="ts">
  import { onMount } from 'svelte';

  // Reads /healthz on mount and surfaces the deployed server version
  // as understated text, for verifying which image a container is
  // actually running.
  //
  // This is the ONLY place an admin can see which build they are on: image
  // tags do not carry the version — :latest and :dev are rolling names and
  // :<sha> answers "which commit", not "which build" — so the server's
  // self-report is the answer.
  //
  // The channel is shown BESIDE the version, never spliced into it: the same
  // commit built on both lanes reports an identical version and differs only
  // in channel, so "2026.09.10.1449 · dev" and "2026.09.10.1449 · stable" are
  // the same code on two lines. Suppressed for stable, which is the
  // unremarkable case and would just be noise on every install.
  //
  // /healthz is unauthenticated, so the bare fetch works without
  // credentials. Renders nothing on parse failure or pre-version
  // images that don't include the field — graceful degradation.

  type Health = { status: string; version?: string; channel?: string };

  let version = $state<string | null>(null);
  let channel = $state<string | null>(null);

  onMount(async () => {
    try {
      const res = await fetch('/healthz');
      if (!res.ok) return;
      const body = (await res.json()) as Partial<Health>;
      if (!body.version) return;
      version = body.version;
      // Reported verbatim rather than validated against an enum — a build
      // claiming something unexpected is better shown than dropped.
      channel = body.channel && body.channel !== 'stable' ? body.channel : null;
    } catch {
      // network / parse error — silent.
    }
  });
</script>

<!-- The value of Settings › About's "Server version" row. -->
{#if version}
  <span class="text-sm tabular-nums text-text-secondary" data-testid="server-version">
    {version}{#if channel}&nbsp;·&nbsp;{channel}{/if}
  </span>
{:else}
  <span class="text-sm text-text-muted">—</span>
{/if}
