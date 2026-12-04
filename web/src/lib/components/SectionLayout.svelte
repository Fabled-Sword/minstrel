<script lang="ts">
  import type { Snippet } from 'svelte';

  // An area laid out as one page per section down a left rail: Settings,
  // Admin and the Collection, so the sections sit in the same place
  // everywhere. On a phone the rail stacks above the page.
  let {
    title,
    intro,
    rail,
    contentClass = 'max-w-[100rem] space-y-6',
    children
  }: {
    title: string;
    /** Lines under the title. */
    intro?: Snippet;
    rail: Snippet;
    /** Pages laid out in SettingsColumns keep the default: the cap only stops
        the columns stretching on a very wide screen. */
    contentClass?: string;
    children?: Snippet;
  } = $props();
</script>

<div class="space-y-4">
  <header class="space-y-1">
    <h1 class="font-display text-2xl font-medium text-text-primary">{title}</h1>
    {@render intro?.()}
  </header>
  <div class="md:grid md:grid-cols-[11rem_minmax(0,1fr)] md:gap-6">
    <div class="mb-4 md:mb-0">
      <div class="md:sticky md:top-4">
        {@render rail()}
      </div>
    </div>
    <div class="min-w-0 {contentClass}">
      {@render children?.()}
    </div>
  </div>
</div>
