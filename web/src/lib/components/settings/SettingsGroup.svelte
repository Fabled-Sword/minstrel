<script lang="ts">
  import type { Snippet } from 'svelte';

  // A group of settings on a Settings page: a titled card whose
  // rows are SettingRows, ruled apart. A settings page reads as a menu,
  // so a group carries a title and, at most, one short line.

  let {
    title,
    hint,
    id,
    children
  }: { title: string; hint?: string; id?: string; children: Snippet } = $props();
</script>

<section {id} class="rounded-lg border border-border bg-surface">
  <header class="px-4 pt-3 pb-2">
    <h2 class="text-base font-medium text-text-primary">{title}</h2>
    {#if hint}
      <p class="text-xs text-text-secondary">{hint}</p>
    {/if}
  </header>
  <div class="divide-y divide-border border-t border-border">
    {@render children()}
  </div>
</section>
