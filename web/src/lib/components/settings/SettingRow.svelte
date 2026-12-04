<script lang="ts">
  import type { Snippet } from 'svelte';

  // One setting: its name and at most one short line on the
  // left, its control at the end. `for` names the control's id so the name
  // labels it. `hint` is a line of text, or a snippet when it needs a link.
  // A control too wide to sit beside the name (a form field on a phone)
  // wraps beneath it.

  let {
    label,
    hint,
    for: forId,
    children
  }: { label: string; hint?: string | Snippet; for?: string; children?: Snippet } = $props();
</script>

<div class="flex flex-wrap items-center gap-x-4 gap-y-2 px-4 py-3">
  <div class="min-w-0 flex-1">
    {#if forId}
      <label for={forId} class="block text-sm text-text-primary">{label}</label>
    {:else}
      <span class="block text-sm text-text-primary">{label}</span>
    {/if}
    {#if typeof hint === 'function'}
      <p class="text-xs text-text-secondary">{@render hint()}</p>
    {:else if hint}
      <p class="text-xs text-text-secondary">{hint}</p>
    {/if}
  </div>
  {#if children}
    <div class="flex shrink-0 items-center gap-2">
      {@render children()}
    </div>
  {/if}
</div>
