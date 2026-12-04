<script lang="ts">
  // The line a settings card shows in place of its rows until they load:
  // "Loading…", or what failed to load with a Try again.
  let { failed, what, retry }: { failed: boolean; what: string; retry: () => void } = $props();
</script>

{#if failed}
  <p class="px-4 py-3 text-sm text-error-fg">
    Couldn't load {what}.
    <button type="button" class="underline hover:no-underline" onclick={retry}>Try again</button>
  </p>
{:else}
  <p class="px-4 py-3 text-sm text-text-secondary">Loading…</p>
{/if}
