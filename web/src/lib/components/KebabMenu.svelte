<script lang="ts">
  import type { Snippet } from 'svelte';
  import { MoreVertical } from '@lucide/svelte';

  // The ⋮ trigger and its popover, shared by every overflow menu. A click
  // anywhere else or Escape closes it. Popovers a menu opens from its items
  // (Add to playlist, Report a problem) render in `after`, beside the menu,
  // and close through onclose.
  let {
    label,
    open = $bindable(false),
    direction = 'down',
    width = 'w-56',
    triggerClass = 'rounded p-1 text-text-muted hover:text-text-primary',
    iconSize = 16,
    class: klass = '',
    popoverOpen = false,
    onclose,
    children,
    after
  }: {
    /** The trigger's accessible name, e.g. "Album actions for Blue". */
    label: string;
    open?: boolean;
    /** 'up' opens above the trigger, for use near the bottom of the screen. */
    direction?: 'up' | 'down';
    width?: string;
    triggerClass?: string;
    iconSize?: number;
    class?: string;
    /** Whether a popover in `after` is open, so Escape and an outside click
        reach it too. */
    popoverOpen?: boolean;
    /** Called when the menu closes on an outside click or Escape; close the
        `after` popovers here. Escape closes every one of them; an outside
        click leaves alone any that keep their own clicks. */
    onclose?: (why: 'outside' | 'escape') => void;
    children: Snippet;
    after?: Snippet;
  } = $props();

  function closeOn(why: 'outside' | 'escape') {
    open = false;
    onclose?.(why);
  }

  function onKeydown(e: KeyboardEvent) {
    if (e.key !== 'Escape' || (!open && !popoverOpen)) return;
    e.preventDefault();
    closeOn('escape');
  }
</script>

<svelte:window
  onclick={() => (open || popoverOpen) && closeOn('outside')}
  onkeydown={onKeydown}
/>

<div class="relative inline-block {klass}">
  <button
    type="button"
    aria-label={label}
    aria-haspopup="menu"
    aria-expanded={open}
    onclick={(e) => {
      // A menu can sit inside a card's link; its trigger never follows it.
      e.preventDefault();
      e.stopPropagation();
      open = !open;
    }}
    class={triggerClass}
  >
    <MoreVertical size={iconSize} strokeWidth={1} />
  </button>

  {#if open}
    <!-- svelte-ignore a11y_click_events_have_key_events -->
    <!-- The onclick keeps a click inside the menu from reaching the window
         handler that closes it; Escape is handled on the window. -->
    <div
      role="menu"
      tabindex="-1"
      class="absolute right-0 z-20 {width} rounded-md border border-border bg-surface p-1 shadow-lg
             {direction === 'up' ? 'bottom-full mb-1' : 'top-full mt-1'}"
      onclick={(e) => e.stopPropagation()}
    >
      {@render children()}
    </div>
  {/if}

  {@render after?.()}
</div>
