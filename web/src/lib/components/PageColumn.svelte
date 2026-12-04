<script lang="ts">
  // The centred column every track-list page sits in: album, playlist, Liked,
  // History and Search → Tracks. Shelf and grid pages (Home, Library,
  // Artist, Search) stay full width, since a narrow column would cost them
  // cards.
  import type { Snippet } from 'svelte';

  let { children }: { children: Snippet } = $props();
</script>

<div class="mx-auto w-full max-w-4xl space-y-4 px-4 py-6">
  {@render children()}
</div>
