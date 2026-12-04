<script lang="ts">
  import { plural } from '#lib/utils/plural.js';
  import { page } from '$app/state';
  import { pageTitle } from '#lib/branding.js';
  import { Copy, Info, Play, TriangleAlert } from 'lucide-svelte';
  import { playQueue } from '#lib/player/store.svelte.js';
  import {
    createDuplicatesQuery,
    createResolvedDuplicatesQuery,
    runDuplicateSweep,
    dismissDuplicateGroup,
    mergeDuplicateGroup,
    removeWrongSlotFiles
  } from '#lib/api/admin.js';
  import { errMessage } from '#lib/api/errors.js';
  import { pushToast } from '#lib/stores/toast.svelte.js';
  import { relativeTime } from '#lib/utils/relativeTime.js';
  import { formatBytes } from '#lib/utils/bytes.js';
  import { formatDuration } from '#lib/media/duration.js';
  import type {
    AdminDuplicateGroup,
    AdminDuplicateMember,
    DuplicatesView,
    TrackRef,
    ResolvedDuplicateActivity
  } from '#lib/api/types.js';
  import ListContinuation from '#lib/components/ListContinuation.svelte';
  import TabStrip from '#lib/components/TabStrip.svelte';

  // Tracks the duplicate sweep believes hold one recording. The resolver
  // never removes a file on its own, since other programs file music into the
  // library too: it links copies of one song so they count once, and dismisses
  // distinct versions. Groups come in two tabs: those that need an admin, and
  // the same song on different releases, which is kept on purpose. A third tab
  // lists what the resolver settled.
  //
  // Dismissing a group says "these are not duplicates", and the sweep will not
  // propose that set again. On the cross-release tab it reads "Not the same
  // song" and also undoes the link that made the copies one song. Merging
  // keeps one copy, moves the others' likes, plays and playlist entries onto
  // it, and deletes their files, so it asks twice.
  //
  // Except for one recording filling several of an album's slots (class
  // mismatch), where a merge is the wrong answer: it keeps one copy's
  // title whether or not it is the audio's. There an admin says which song the
  // recording is (the group's note says when MusicBrainz or AcoustID could
  // tell), or that they can't tell: copies in other songs' slots are removed,
  // and those tracks wait in Needs a file until a good copy is in the library
  // folder.

  type Tab = DuplicatesView | 'resolved';
  const fromUrl = page.url.searchParams.get('view');
  let tab = $state<Tab>(fromUrl === 'cross_release' || fromUrl === 'resolved' ? fromUrl : 'review');
  // The resolved tab still reads the review query: it carries the sweep state
  // and every tab's count.
  const groupView = $derived<DuplicatesView>(tab === 'cross_release' ? 'cross_release' : 'review');

  let sweeping = $state(false);
  let dismissing = $state<string | null>(null);
  // Per group: which copy to keep (defaults to the proposed survivor) and the
  // two-click confirm.
  let keepChoice = $state<Record<string, string>>({});
  let confirmingMerge = $state<string | null>(null);
  let merging = $state<string | null>(null);
  // Per wrong-slot group: the copy whose title the recording is, absent when
  // an admin can't tell, and the same two-click confirm.
  let slotPick = $state<Record<string, string>>({});
  let confirmingRemoveSlots = $state<string | null>(null);
  let removingSlots = $state<string | null>(null);

  const queryStore = $derived(createDuplicatesQuery(groupView));
  const query = $derived($queryStore);
  const first = $derived(query.data?.pages?.[0]);
  const groups = $derived(
    (query.data?.pages ?? []).flatMap((p) => p.groups) as AdminDuplicateGroup[]
  );
  const counts = $derived(first?.counts);
  const sweep = $derived(first?.sweep);
  const prints = $derived(first?.fingerprints);

  const resolvedStore = createResolvedDuplicatesQuery();
  const resolved = $derived($resolvedStore);
  const activity = $derived(
    (resolved.data?.pages ?? []).flatMap((p) => p.items) as ResolvedDuplicateActivity[]
  );

  const tabs = $derived([
    { id: 'review' as Tab, label: 'Needs review', count: counts?.review },
    { id: 'cross_release' as Tab, label: 'Across releases', count: counts?.cross_release },
    { id: 'resolved' as Tab, label: 'Resolved automatically', count: counts?.resolved }
  ]);

  async function onRunSweep() {
    sweeping = true;
    try {
      await runDuplicateSweep();
      pushToast('Duplicate sweep started.');
      query.refetch();
    } catch (e: unknown) {
      pushToast(errMessage(e), 'error');
    } finally {
      sweeping = false;
    }
  }

  async function onDismiss(group: AdminDuplicateGroup) {
    dismissing = group.id;
    try {
      await dismissDuplicateGroup(group.id);
      pushToast('Marked as not duplicates.');
      query.refetch();
    } catch (e: unknown) {
      pushToast(errMessage(e), 'error');
    } finally {
      dismissing = null;
    }
  }

  function keeperOf(group: AdminDuplicateGroup): string {
    return keepChoice[group.id] ?? group.survivor_track_id;
  }

  async function onMerge(group: AdminDuplicateGroup) {
    // First click arms; the second, on the button that now names how many files
    // go, does it. A merge deletes files, and nothing brings them back.
    if (confirmingMerge !== group.id) {
      confirmingMerge = group.id;
      return;
    }
    confirmingMerge = null;
    merging = group.id;
    try {
      const result = await mergeDuplicateGroup(group.id, { survivor_track_id: keeperOf(group) });
      pushToast(`Merged. Removed ${plural(result.removed_paths.length, 'file', 'files')}.`);
      query.refetch();
    } catch (e: unknown) {
      pushToast(errMessage(e), 'error');
    } finally {
      merging = null;
    }
  }

  function wrongSlot(g: AdminDuplicateGroup): boolean {
    return g.class === 'mismatch';
  }

  function pickedOf(g: AdminDuplicateGroup): AdminDuplicateMember | undefined {
    return g.members.find((m) => m.track_id === slotPick[g.id]);
  }

  // Close to the server's MatchTitleKey: case, "&" and punctuation aside.
  function songKey(title: string): string {
    return title.toLowerCase().replace(/&/g, 'and').replace(/[^\p{L}\p{N}]/gu, '');
  }

  // The copies that go: every one when an admin can't tell, else those
  // under another title. A copy under the picked title is the song held twice,
  // and the next sweep merges it.
  function slotRemovals(g: AdminDuplicateGroup): AdminDuplicateMember[] {
    const picked = pickedOf(g);
    if (!picked) return g.members;
    return g.members.filter((m) => songKey(m.title) !== songKey(picked.title));
  }

  async function onRemoveSlots(group: AdminDuplicateGroup) {
    if (confirmingRemoveSlots !== group.id) {
      confirmingRemoveSlots = group.id;
      return;
    }
    confirmingRemoveSlots = null;
    removingSlots = group.id;
    try {
      const result = await removeWrongSlotFiles(group.id, { keep_track_id: slotPick[group.id] ?? '' });
      const removed = `Removed ${plural(result.removed_paths.length, 'file', 'files')}`;
      pushToast(`${removed}. Their tracks wait in Needs a file until a good copy is in the library.`);
      query.refetch();
    } catch (e: unknown) {
      pushToast(errMessage(e), 'error');
    } finally {
      removingSlots = null;
    }
  }

  // "Identical audio" and "same recording" are different claims, and an
  // operator deciding whether to merge needs to know which one they are
  // looking at before anything else.
  function matchPercent(g: AdminDuplicateGroup): number {
    return Math.round((1 - (g.worst_bit_error_rate ?? 0)) * 100);
  }

  function tierLabel(g: AdminDuplicateGroup): string {
    if (g.tier === 'exact') return 'Identical audio';
    return `Same music · ${matchPercent(g)}% match`;
  }

  // What the match rests on, said outright: the copies' sizes and lengths sit
  // beside them, and read alone they make the match look like a guess made
  // from them.
  function evidence(g: AdminDuplicateGroup): string {
    if (g.tier === 'exact') {
      return 'Matched on the audio itself: these files hold the same audio data, byte for byte, once their tags are set aside.';
    }
    return `Matched by listening, not by size or length: ${matchPercent(g)}% of their audio fingerprints agree, so these files play the same music.`;
  }

  // The same audio under different titles means at least one file's tags are
  // wrong, and the recording the other title names may not be in the library at
  // all: a file titled "WWW" can be a second copy of "WWW (instrumental)",
  // with the vocal missing and nothing to say so, and one recording can fill
  // many of an album's tracks, each cut to its own song's length. An acoustic
  // match
  // spans encodings, where a "Remastered" suffix is routine rather than a lie,
  // so there it is raised only when the resolver found different songs on one
  // album (class mismatch).
  function differingTitles(g: AdminDuplicateGroup): string[] {
    if (g.tier !== 'exact' && g.class !== 'mismatch') return [];
    const byKey = new Map<string, string>();
    for (const m of g.members) {
      const title = m.title.trim().replace(/\s+/g, ' ');
      const key = title.toLowerCase();
      if (!byKey.has(key)) byKey.set(key, title);
    }
    return byKey.size > 1 ? [...byKey.values()] : [];
  }

  function quotedList(titles: string[]): string {
    const q = titles.map((t) => `“${t}”`);
    return q.length <= 2 ? q.join(' and ') : `${q.slice(0, -1).join(', ')} and ${q[q.length - 1]}`;
  }

  // What the copy carries is the fact that decides which to keep.
  function historyLabel(m: AdminDuplicateMember): string {
    if (m.like_count === 0 && m.play_count === 0) return 'no likes or plays';
    return `${plural(m.like_count, 'like', 'likes')} · ${plural(m.play_count, 'play', 'plays')}`;
  }

  function position(m: AdminDuplicateMember): string {
    const parts: string[] = [];
    if (m.disc_number != null) parts.push(`disc ${m.disc_number}`);
    if (m.track_number != null) parts.push(`track ${m.track_number}`);
    return parts.join(', ');
  }

  function basename(path: string): string {
    return path.slice(path.lastIndexOf('/') + 1);
  }

  // Hearing the copies settles what the fingerprints claim.
  function play(m: AdminDuplicateMember) {
    const track: TrackRef = {
      id: m.track_id,
      title: m.title,
      album_id: m.album_id,
      album_title: m.album_title,
      artist_id: m.artist_id,
      artist_name: m.artist_name,
      duration_sec: m.duration_sec,
      stream_url: m.stream_url
    };
    playQueue([track], 0);
  }
</script>

<svelte:head><title>{pageTitle('Collection · Duplicates')}</title></svelte:head>

<div class="space-y-6">
  <header class="space-y-1">
    <div class="flex items-center justify-between gap-4">
      <h2 class="font-display text-2xl font-medium text-text-primary">Duplicates</h2>
      <button
        type="button"
        onclick={onRunSweep}
        disabled={sweeping || sweep?.state === 'running'}
        class="flex h-8 items-center gap-1 rounded-md bg-action-primary px-4 text-sm text-action-fg hover:opacity-90 disabled:opacity-50"
      >
        {sweeping ? 'Starting…' : 'Sweep now'}
      </button>
    </div>
    <p class="text-text-secondary">
      Tracks that hold the same recording more than once. Most settle on their own: a song held twice
      on one album is merged, copies on different releases count as one song, two versions of a song
      are left alone, and a file filling another song's track slot is removed, its track waiting in
      Needs a file. What's left here needs you.
    </p>
  </header>

  {#if sweep}
    <p class="text-sm text-text-secondary" data-testid="sweep-status">
      {#if sweep.state === 'never'}
        The duplicate sweep hasn't run yet.
      {:else if sweep.state === 'running'}
        Sweeping now — started {relativeTime(sweep.started_at ?? '')}.
      {:else}
        Last swept {relativeTime(sweep.finished_at ?? '')}, comparing
        {(sweep.candidates ?? 0).toLocaleString()} tracks.
        {#if sweep.error_message}
          <span class="text-error-fg">It stopped early: {sweep.error_message}</span>
        {/if}
      {/if}
      {#if prints && prints.pending > 0}
        {#if prints.enabled === false}
          Fingerprinting is off, so {prints.pending.toLocaleString()} tracks without a current
          fingerprint aren't compared.
        {:else}
          {prints.pending.toLocaleString()} tracks are still waiting for a fingerprint and join
          the comparison once they have one.
        {/if}
      {/if}
    </p>
  {/if}

  <TabStrip items={tabs} bind:value={tab} ariaLabel="Duplicates" />

  {#if tab === 'resolved'}
    {#if resolved.isPending}
      <p class="text-text-secondary">Loading…</p>
    {:else if resolved.isError && !resolved.isFetchNextPageError}
      <p class="text-sm text-error-fg">
      Couldn't load what was resolved.
      <button type="button" class="underline hover:no-underline" onclick={() => resolved.refetch()}>Try again</button>
    </p>
    {:else if activity.length === 0}
      <div class="rounded-lg border border-border bg-surface p-6 text-center" data-testid="resolved-empty">
        <Copy size={28} strokeWidth={1} class="mx-auto text-text-muted" />
        <p class="mt-3 text-text-primary">Nothing resolved automatically yet.</p>
        <p class="mt-1 text-sm text-text-secondary">
          What Minstrel settled on its own is listed here.
        </p>
      </div>
    {:else}
      <ul class="divide-y divide-border rounded-lg border border-border bg-surface">
        {#each activity as item (item.id)}
          {@const removed = item.details.removed ?? []}
          <li class="space-y-1 px-4 py-3 text-sm" data-testid="resolved-item">
            {#if item.action === 'duplicate_dismiss'}
              <p class="text-text-primary">
                {item.details.artist}: {(item.details.titles ?? []).join(' and ')} are different versions,
                not duplicates. Both kept.
              </p>
            {:else if item.action === 'duplicate_wrong_file' && !item.details.kept_title}
              <p class="text-text-primary">
                {item.details.artist}: one recording was filed as {removed.map((r) => r.title).join(' and ')},
                and it is none of them. Removed; those tracks wait in Needs a file.
              </p>
            {:else if item.action === 'duplicate_wrong_file'}
              <p class="text-text-primary">
                {item.details.artist}: the recording of {item.details.kept_title} was also filed as
                {removed.map((r) => r.title).join(', ')}. Removed from there; those tracks wait in Needs a file.
              </p>
            {:else}
              <p class="text-text-primary">
                Kept <span class="font-mono text-xs">{basename(item.details.survivor_path ?? '')}</span>
                {#if item.details.survivor_reason}
                  <span class="text-text-secondary">({item.details.survivor_reason})</span>
                {/if}
                and removed {plural(removed.length, 'file', 'files')}.
              </p>
            {/if}
            {#if item.action !== 'duplicate_dismiss'}
              {#each removed as r (r.track_id)}
                <p class="truncate font-mono text-xs text-text-muted" title={r.file_path}>{r.file_path}</p>
              {/each}
            {/if}
            <p class="text-xs text-text-muted">{relativeTime(item.created_at)}</p>
          </li>
        {/each}
      </ul>
      <ListContinuation
        hasMore={resolved.hasNextPage}
        loading={resolved.isFetchingNextPage}
        failed={resolved.isFetchNextPageError}
        onMore={() => resolved.fetchNextPage()}
      />
    {/if}
  {:else if query.isPending}
    <p class="text-text-secondary">Loading duplicates…</p>
  {:else if query.isError && !query.isFetchNextPageError}
    <p class="text-sm text-error-fg">
      Couldn't load the duplicates report.
      <button type="button" class="underline hover:no-underline" onclick={() => query.refetch()}>Try again</button>
    </p>
  {:else if groups.length === 0}
    <!-- Several states all show zero groups and mean different things. Telling
         them apart is what stops an empty page reading as a broken feature. -->
    <div class="rounded-lg border border-border bg-surface p-6 text-center" data-testid="empty-state">
      <Copy size={28} strokeWidth={1} class="mx-auto text-text-muted" />
      {#if prints && prints.total > 0 && prints.fingerprinted === 0}
        <p class="mt-3 text-text-primary">Nothing to compare yet.</p>
        <p class="mt-1 text-sm text-text-secondary">
          {#if prints.enabled === false}
            Fingerprinting is off, so no track has a fingerprint to compare. Turn it on under
            <a href="/admin/library#fingerprints" class="text-accent-fg hover:underline">Library</a>.
          {:else}
            The library is still being fingerprinted — {prints.pending.toLocaleString()} tracks to go.
            Duplicates appear here as the sweep finds them.
          {/if}
        </p>
      {:else if sweep?.state === 'never'}
        <p class="mt-3 text-text-primary">The sweep hasn't run yet.</p>
        <p class="mt-1 text-sm text-text-secondary">
          It runs on its own whenever new fingerprints arrive, or now if you start it.
        </p>
      {:else if sweep?.state === 'running'}
        <p class="mt-3 text-text-primary">Sweeping…</p>
        <p class="mt-1 text-sm text-text-secondary">Anything it finds will appear here.</p>
      {:else if tab === 'cross_release'}
        <p class="mt-3 text-text-primary">No songs repeated across releases.</p>
        <p class="mt-1 text-sm text-text-secondary">
          A single and the album it's on, or two editions of one album, show here. Each copy
          belongs to its own release, so none is removed. They count as one song: a like on one
          is a like on all, and a mix plays it once.
        </p>
      {:else}
        <p class="mt-3 text-text-primary">Nothing needs review.</p>
        <p class="mt-1 text-sm text-text-secondary">
          A group appears when two tracks hold identical audio, or the same recording in a
          different encoding, and it can't be settled on its own. Groups you dismiss don't come
          back.
        </p>
      {/if}
    </div>
  {:else}
    <ul class="space-y-4">
      {#each groups as group (group.id)}
        {@const titles = differingTitles(group)}
        <li class="overflow-hidden rounded-lg border border-border bg-surface" data-testid="duplicate-group">
          <div class="flex items-center justify-between gap-4 border-b border-border px-4 py-3">
            <div class="min-w-0">
              <h3 class="text-sm text-text-primary" data-testid="duplicate-tier">{tierLabel(group)}</h3>
              <p class="text-xs text-text-secondary">Found {relativeTime(group.detected_at)}</p>
            </div>
            <div class="flex shrink-0 items-center gap-2">
              <button
                type="button"
                onclick={() => onDismiss(group)}
                disabled={dismissing === group.id || merging === group.id || removingSlots === group.id}
                class="rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50"
              >
                {tab === 'cross_release' ? 'Not the same song' : 'Not duplicates'}
              </button>
              {#if wrongSlot(group)}
                {@const picked = pickedOf(group)}
                <button
                  type="button"
                  onclick={() => onRemoveSlots(group)}
                  disabled={removingSlots === group.id}
                  class="rounded-md px-3 py-1.5 text-sm disabled:opacity-50 {confirmingRemoveSlots === group.id
                    ? 'bg-action-destructive text-action-fg hover:opacity-90'
                    : 'border border-border text-text-primary hover:bg-surface-hover'}"
                >
                  {#if removingSlots === group.id}
                    Removing…
                  {:else if confirmingRemoveSlots === group.id}
                    Remove {plural(slotRemovals(group).length, 'file', 'files')}
                  {:else if picked}
                    Keep “{picked.title}”…
                  {:else}
                    Remove the copies…
                  {/if}
                </button>
              {:else}
                <button
                  type="button"
                  onclick={() => onMerge(group)}
                  disabled={merging === group.id}
                  class="rounded-md px-3 py-1.5 text-sm disabled:opacity-50 {confirmingMerge === group.id
                    ? 'bg-action-destructive text-action-fg hover:opacity-90'
                    : 'border border-border text-text-primary hover:bg-surface-hover'}"
                >
                  {#if merging === group.id}
                    Merging…
                  {:else if confirmingMerge === group.id}
                    Remove {plural(group.members.length - 1, 'file', 'files')} and merge
                  {:else}
                    Merge…
                  {/if}
                </button>
              {/if}
            </div>
          </div>

          {#if group.resolve_note}
            <p
              class="flex items-start gap-2 border-b border-border px-4 py-3 text-xs text-text-secondary"
              data-testid="resolve-note"
            >
              <Info size={14} class="mt-0.5 shrink-0 text-text-muted" aria-hidden="true" />
              <span>{group.resolve_note}</span>
            </p>
          {/if}

          <p class="border-b border-border px-4 py-3 text-xs text-text-secondary" data-testid="match-evidence">
            {evidence(group)}
          </p>

          {#if titles.length > 0}
            <p
              class="flex items-start gap-2 border-b border-border bg-surface-hover px-4 py-3 text-xs text-text-secondary"
              data-testid="title-mismatch"
            >
              <TriangleAlert size={14} class="mt-0.5 shrink-0 text-warning-fg" aria-hidden="true" />
              <span>
                {group.tier === 'exact' ? 'The audio is identical' : 'The music is the same'}, but the
                copies are titled {quotedList(titles)}. If those name different recordings, one file is
                mislabelled and the other recording isn't in your library.
                {#if wrongSlot(group)}
                  Play them. If you know which song this is, pick the copy with that title. If you can't
                  tell, get the album again: every copy goes, and it's fetched from another release.
                {:else}
                  Play each and keep the copy whose title matches what you hear.
                {/if}
              </span>
            </p>
          {/if}

          {#if confirmingRemoveSlots === group.id}
            {@const picked = pickedOf(group)}
            <div class="space-y-2 border-b border-border bg-surface-hover px-4 py-3 text-sm" data-testid="refetch-confirm">
              <p class="text-text-primary">
                {#if picked}
                  The copy titled “{picked.title}” stays, and {plural(slotRemovals(group).length, 'copy', 'copies')}
                  under other titles will be deleted from disk.
                {:else}
                  All {plural(group.members.length, 'copy', 'copies')} will be deleted from disk.
                {/if}
                Their tracks stay, marked missing, with their likes and plays, until a good copy is in the
                library folder.
              </p>
              <button
                type="button"
                class="text-xs text-text-secondary underline hover:text-text-primary"
                onclick={() => (confirmingRemoveSlots = null)}
              >
                Cancel
              </button>
            </div>
          {/if}

          {#if confirmingMerge === group.id}
            <!-- What the second click will do, said plainly before it is done. -->
            <div class="space-y-2 border-b border-border bg-surface-hover px-4 py-3 text-sm" data-testid="merge-confirm">
              <p class="text-text-primary">
                The copy marked Keep stays. The other {plural(group.members.length - 1, 'file', 'files')} will be
                deleted from disk, and their likes, plays and playlist entries move to the copy kept.
              </p>
              <button
                type="button"
                class="text-xs text-text-secondary underline hover:text-text-primary"
                onclick={() => (confirmingMerge = null)}
              >
                Cancel
              </button>
            </div>
          {/if}

          <ul class="divide-y divide-border">
            {#each group.members as m (m.track_id)}
              {@const keep = !wrongSlot(group) && keeperOf(group) === m.track_id}
              {@const proposed = m.track_id === group.survivor_track_id}
              <li class="flex items-start gap-3 px-4 py-3" data-testid="duplicate-member">
                {#if wrongSlot(group)}
                  <!-- No copy is proposed: which song the recording is, is the
                       question, and nothing here can answer it. -->
                  <input
                    type="radio"
                    name="song-{group.id}"
                    class="mt-1"
                    checked={slotPick[group.id] === m.track_id}
                    onchange={() => (slotPick[group.id] = m.track_id)}
                    aria-label="This is {m.title}, {m.file_path}"
                  />
                {:else}
                  <input
                    type="radio"
                    name="keep-{group.id}"
                    class="mt-1"
                    checked={keeperOf(group) === m.track_id}
                    onchange={() => (keepChoice[group.id] = m.track_id)}
                    aria-label="Keep {m.title}, {m.file_format.toUpperCase()}, {m.file_path}"
                  />
                {/if}
                <div class="min-w-0 flex-1 space-y-0.5">
                  <div class="flex flex-wrap items-center gap-2">
                    <span class="truncate text-sm text-text-primary">{m.title}</span>
                    {#if wrongSlot(group) && slotPick[group.id] === m.track_id}
                      <span class="shrink-0 rounded-full bg-accent-tint px-2 py-0.5 text-xs text-accent-fg" data-testid="song-badge">
                        The recording is this song
                      </span>
                    {/if}
                    {#if keep}
                      <!-- The copy the merge will keep: the proposed one with the
                           rule that chose it, or the one an admin picked. The
                           badge follows the pick, as the merge does. -->
                      <span
                        class="shrink-0 rounded-full bg-accent-tint px-2 py-0.5 text-xs text-accent-fg"
                        data-testid="survivor-badge"
                        title={proposed ? `Proposed to keep: ${group.survivor_reason}` : 'Your pick'}
                      >
                        Keep · {proposed ? group.survivor_reason : 'your pick'}
                      </span>
                    {/if}
                  </div>
                  <div class="truncate text-xs text-text-secondary">
                    {m.artist_name} · {m.album_title}{position(m) ? ` · ${position(m)}` : ''}
                  </div>
                  <div class="truncate font-mono text-xs text-text-muted" title={m.file_path}>
                    {m.file_path}
                  </div>
                </div>
                <button
                  type="button"
                  onclick={() => play(m)}
                  class="mt-0.5 shrink-0 rounded-md p-1.5 text-text-secondary hover:bg-surface-hover hover:text-text-primary"
                  aria-label="Play {m.title}"
                  data-testid="member-play"
                >
                  <Play size={16} aria-hidden="true" />
                </button>
                <div class="shrink-0 space-y-0.5 text-right text-xs text-text-muted">
                  <div data-testid="member-file">{m.file_format.toUpperCase()} · {formatBytes(m.file_size)} · {formatDuration(m.duration_sec)}</div>
                  <div data-testid="member-history">{historyLabel(m)}</div>
                </div>
              </li>
            {/each}
          </ul>
          {#if wrongSlot(group) && pickedOf(group)}
            <button
              type="button"
              class="w-full border-t border-border px-4 py-2 text-left text-xs text-text-secondary underline hover:text-text-primary"
              onclick={() => delete slotPick[group.id]}
            >
              I can't tell which song it is
            </button>
          {/if}
        </li>
      {/each}
    </ul>

    <ListContinuation
      hasMore={query.hasNextPage}
      loading={query.isFetchingNextPage}
      failed={query.isFetchNextPageError}
      onMore={() => query.fetchNextPage()}
    />
  {/if}

  <!-- Fingerprinting is set under Library; the line says where,
       since turning it back on is how an empty report gets out of that state. -->
  <p class="text-xs text-text-secondary" data-testid="fingerprint-settings-link">
    Fingerprinting is {prints?.enabled === false ? 'off' : 'on'}. It's set under
    <a href="/admin/library#fingerprints" class="text-accent-fg hover:underline">Library</a>.
  </p>
</div>
