<script lang="ts">
  // The box every track list sits in. No fill of its own:
  // the rows stripe themselves, and a filled box would hide the stripe.
  // Rows are direct children so `odd:` counts them.
  //
  // The box does not clip its rows: a row's menu opens past the box's edge,
  // and in a short list (one search result) clipping would hide it. The first
  // and last rows round their own corners instead, so their fill stays inside
  // the border.
  import type { Snippet } from 'svelte';

  let { children }: { children: Snippet } = $props();
</script>

<div
  class="rounded-md border border-border [&>:first-child]:rounded-t-md [&>:last-child]:rounded-b-md"
>
  {@render children()}
</div>
