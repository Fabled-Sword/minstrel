<script lang="ts">
  import type { Snippet } from 'svelte';

  // A settings page's groups laid out for the width it has:
  // one column on a phone or a narrow window, two side by side on a wide
  // screen, so a wide window shows more at once instead of one narrow strip
  // with empty space beside it. Each column stays narrow enough that a row's
  // control sits near its name. `main` holds the groups read first; `side`
  // the ones beside them (signed-in devices beside the profile, say). A
  // page with only `main` keeps its groups to one column's width.

  let { main, side }: { main: Snippet; side?: Snippet } = $props();
</script>

<div class="grid items-start gap-6 xl:grid-cols-2">
  <div class="min-w-0 space-y-6">
    {@render main()}
  </div>
  {#if side}
    <div class="min-w-0 space-y-6">
      {@render side()}
    </div>
  {/if}
</div>
