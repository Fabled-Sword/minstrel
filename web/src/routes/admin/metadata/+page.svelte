<script lang="ts">
  import { pageTitle } from '#lib/branding.js';
  import { useQueryClient } from '@tanstack/svelte-query';
  import {
    createCoverProvidersQuery,
    updateCoverProvider,
    testCoverProvider,
    createTagProvidersQuery,
    updateTagProvider,
    testTagProvider
  } from '#lib/api/admin.js';
  import { qk } from '#lib/api/queries.js';
  import AcoustIDCard from '#lib/components/AcoustIDCard.svelte';
  import ProviderGroup from '#lib/components/admin/ProviderGroup.svelte';
  import LookupSettingsCard from '#lib/components/admin/LookupSettingsCard.svelte';
  import SettingsColumns from '#lib/components/settings/SettingsColumns.svelte';

  // Admin › Metadata sources: the outside sources Minstrel asks
  // about your music. AcoustID names a recording from its sound; the cover
  // art and tag sources share one block; the other lookups have a switch each.

  const client = useQueryClient();
  const coverStore = createCoverProvidersQuery();
  const tagStore = createTagProvidersQuery();

  async function saveCover(id: string, patch: { enabled?: boolean; api_key?: string }) {
    const result = await updateCoverProvider(id, patch);
    await client.invalidateQueries({ queryKey: qk.coverProviders() });
    // A change to the sources opens covers no source had to another try.
    if (result.version_bumped) await client.invalidateQueries({ queryKey: qk.coverage() });
    return result;
  }

  async function saveTag(id: string, patch: { enabled?: boolean; api_key?: string }) {
    const result = await updateTagProvider(id, patch);
    await client.invalidateQueries({ queryKey: qk.tagProviders() });
    return result;
  }

  const link = 'underline hover:no-underline';
</script>

<svelte:head><title>{pageTitle('Admin · Metadata sources')}</title></svelte:head>

<h2 class="sr-only">Metadata sources</h2>

{#snippet coverNote(p: { id: string })}
  {#if p.id === 'theaudiodb'}
    Works with the public key;
    <a class={link} href="https://www.theaudiodb.com/api_apply.php" target="_blank" rel="noopener noreferrer"
      >a free key of your own</a
    > gets its own quota.
  {/if}
{/snippet}

{#snippet tagNote(p: { id: string })}
  {#if p.id === 'musicbrainz'}
    Needs no key; matches by MusicBrainz id.
  {:else if p.id === 'lastfm'}
    Matches by artist and title.
    <a class={link} href="https://www.last.fm/api/account/create" target="_blank" rel="noopener noreferrer"
      >Get a free key</a
    >.
  {/if}
{/snippet}

<SettingsColumns>
  {#snippet main()}
    <AcoustIDCard />
  {/snippet}
  {#snippet side()}
    <ProviderGroup
      title="Cover art"
      hint="Asked in this order for covers and artist images; the first to have one wins."
      noun="cover art sources"
      query={$coverStore}
      save={saveCover}
      test={testCoverProvider}
      keyPlaceholder="Empty uses the public key"
      note={coverNote}
    />
    <ProviderGroup
      title="Tags"
      hint="Styles and moods for each track, merged from every source switched on."
      noun="tag sources"
      query={$tagStore}
      save={saveTag}
      test={testTagProvider}
      keyPlaceholder="Paste a key to use this source"
      note={tagNote}
    />
    <LookupSettingsCard />
  {/snippet}
</SettingsColumns>
