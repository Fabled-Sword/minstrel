<script lang="ts">
  import SectionLayout from '#lib/components/SectionLayout.svelte';
  import { createAdminSummaryQuery } from '#lib/api/admin.js';
  import { QUEUES, countOf, queueLabel } from '#lib/admin/queues.js';
  import CollectionRail from '#lib/components/CollectionRail.svelte';

  let { children } = $props<{ children: import('svelte').Snippet }>();

  // The Collection: the library's health. Web-only and admin-only. The
  // queues count from the admin summary, the same read Admin's Overview
  // makes, so a queue that needs you is counted the same in both places.
  const summaryStore = createAdminSummaryQuery();
  const summary = $derived($summaryStore.data);
  const waiting = $derived(QUEUES.filter((d) => countOf(summary, d.key) > 0));
</script>

<SectionLayout title="Collection" contentClass="">
  {#snippet intro()}
    <p class="text-sm text-text-secondary">
      What in the library needs looking at: tracks people reported, songs held twice, files from
      doubtful sources, and the tracks waiting for a good file.
    </p>
    {#if summary}
      {#if waiting.length > 0}
        <p class="text-sm text-text-primary" data-testid="collection-health">
          To look at:
          {#each waiting as d, i (d.key)}<a href={d.href} class="text-accent-fg hover:underline"
              >{queueLabel(d, countOf(summary, d.key))}</a
            >{i < waiting.length - 1 ? ', ' : '.'}
          {/each}
        </p>
      {:else}
        <p class="text-sm text-text-secondary" data-testid="collection-health">Nothing needs you.</p>
      {/if}
    {/if}
  {/snippet}
  {#snippet rail()}
    <CollectionRail {summary} />
  {/snippet}
  {@render children?.()}
</SectionLayout>
