<script lang="ts">
  import { untrack } from 'svelte';
  import { SvelteSet } from 'svelte/reactivity';
  import { goto } from '$app/navigation';
  import { useQueryClient } from '@tanstack/svelte-query';
  import { Bell } from 'lucide-svelte';
  import {
    badgeLabel,
    createNotificationsQuery,
    createUnreadCountQuery,
    markAllNotificationsRead,
    markNotificationRead,
    readAllCutoff,
    type NotificationItem
  } from '#lib/api/notifications.js';
  import { relativeTime } from '#lib/utils/relativeTime.js';

  // The notifications inbox: a bell in the header with an unread badge,
  // opening a panel of what happened while you were away. Opening the panel
  // is reading it: what it shows is marked read at once.

  const client = useQueryClient();
  const unreadStore = createUnreadCountQuery();
  const listStore = createNotificationsQuery();
  const unread = $derived(($unreadStore.data as number | undefined) ?? 0);
  const items = $derived((($listStore.data?.items ?? []) as NotificationItem[]));
  const badge = $derived(badgeLabel(unread));

  let open = $state(false);
  let panelRef: HTMLElement | undefined = $state();
  let buttonRef: HTMLElement | undefined = $state();

  // Same outside-click shape as the user menu in Shell: no stopPropagation on
  // the panel, so SvelteKit's link interception keeps working inside it.
  function handleWindowClick(e: MouseEvent) {
    if (!open) return;
    const target = e.target as Node | null;
    if (!target) return;
    if (panelRef?.contains(target) || buttonRef?.contains(target)) return;
    open = false;
  }

  function refresh() {
    client.invalidateQueries({ queryKey: ['notifications'] });
  }

  // Notices that were unread when the panel showed them. They keep looking
  // new until it closes, so marking them read doesn't hide what is new.
  const fresh = new SvelteSet<string>();

  $effect(() => {
    if (!open) return;
    const unseen = items.filter((i) => !i.read_at && !fresh.has(i.id));
    if (unseen.length === 0) return;
    untrack(() => markSeen(unseen));
  });

  $effect(() => {
    if (!open) untrack(() => fresh.clear());
  });

  async function markSeen(unseen: NotificationItem[]) {
    for (const i of unseen) fresh.add(i.id);
    try {
      await markAllNotificationsRead(readAllCutoff(unseen));
    } catch {
      // The badge stays until the next open marks them, which is the honest state.
      return;
    }
    refresh();
  }

  const looksNew = (item: NotificationItem) => !item.read_at || fresh.has(item.id);

  async function openItem(item: NotificationItem) {
    open = false;
    if (!item.read_at) {
      try {
        await markNotificationRead(item.id);
      } catch {
        // Opening the subject matters more than the read mark; the next
        // refresh shows it unread again, which is the honest state.
      }
      refresh();
    }
    if (item.link) await goto(item.link);
  }
</script>

<svelte:window onclick={handleWindowClick} onkeydown={(e) => e.key === 'Escape' && (open = false)} />

<div class="relative shrink-0">
  <button
    bind:this={buttonRef}
    type="button"
    class="relative flex min-h-[44px] min-w-[44px] items-center justify-center rounded text-text-secondary hover:bg-surface-hover hover:text-text-primary focus-visible:ring-2 focus-visible:ring-accent"
    aria-label={unread > 0 ? `Notifications, ${unread} unread` : 'Notifications'}
    aria-haspopup="dialog"
    aria-expanded={open}
    onclick={() => (open = !open)}
  >
    <Bell size={20} strokeWidth={1.75} aria-hidden="true" />
    {#if badge}
      <span
        data-testid="notification-badge"
        class="absolute right-1 top-1 min-w-[18px] rounded-full bg-text-primary px-1 text-center text-xs leading-[18px] text-background"
        aria-hidden="true"
      >
        {badge}
      </span>
    {/if}
  </button>

  {#if open}
    <div
      bind:this={panelRef}
      class="absolute right-0 z-50 mt-1 flex max-h-[70vh] w-[min(22rem,calc(100vw-2rem))] flex-col rounded border border-border bg-surface shadow-sm"
      role="dialog"
      aria-label="Notifications"
    >
      <div class="border-b border-border px-3 py-2">
        <span class="text-sm font-medium text-text-primary">Notifications</span>
      </div>

      {#if items.length === 0}
        <p class="px-3 py-6 text-center text-sm text-text-secondary">Nothing waiting for you.</p>
      {:else}
        <ul class="overflow-y-auto">
          {#each items as item (item.id)}
            <li class="border-b border-border last:border-b-0">
              <button
                type="button"
                data-testid="notification-item"
                data-unread={looksNew(item) ? 'true' : undefined}
                class="flex w-full gap-2 px-3 py-2 text-left hover:bg-surface-hover focus-visible:ring-2 focus-visible:ring-accent"
                onclick={() => openItem(item)}
              >
                <span
                  class="mt-1.5 h-2 w-2 shrink-0 rounded-full {looksNew(item) ? 'bg-text-primary' : ''}"
                  aria-hidden="true"
                ></span>
                <span class="min-w-0 flex-1">
                  <span
                    class="block text-sm {looksNew(item) ? 'font-medium text-text-primary' : 'text-text-secondary'}"
                  >
                    {item.title}
                    {#if looksNew(item)}<span class="sr-only"> (new)</span>{/if}
                  </span>
                  {#if item.body}
                    <span class="block text-sm text-text-secondary">{item.body}</span>
                  {/if}
                  <span class="block text-xs text-text-muted">{relativeTime(item.created_at)}</span>
                </span>
              </button>
            </li>
          {/each}
        </ul>
      {/if}
    </div>
  {/if}
</div>
