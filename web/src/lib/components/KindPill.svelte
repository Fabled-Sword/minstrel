<script lang="ts">
  import type { Snippet } from 'svelte';

  // A small accent-tinted chip naming what something is, such as a hidden
  // track's reason.
  let { children }: { children: Snippet } = $props();
</script>

<span class="kind-pill">{@render children()}</span>

<style>
  .kind-pill {
    display: inline-flex;
    align-items: center;
    padding: 2px 8px;
    border-radius: 999px;
    font-size: 11px;
    line-height: 14px;
    background: color-mix(in srgb, var(--fs-accent) 15%, transparent);
    color: var(--fs-accent-fg);
  }
</style>
