<script lang="ts">
  // Asks before something that can't be undone: deleting a playlist or an
  // account, removing or forgetting a file. The body says what goes; the
  // confirm button names the act and wears the destructive action colour
  // (oxblood), which the design system keeps apart from the error colour: an
  // error is a failure that already happened. Android's twin is
  // ConfirmDestructiveDialog.
  import type { Snippet } from 'svelte';
  import Modal from './Modal.svelte';
  import type { IconProp } from './TrackMenuItem.svelte';

  let {
    title,
    open,
    confirmLabel,
    busyLabel,
    confirmAriaLabel,
    icon: Icon,
    busy = false,
    onCancel,
    onConfirm,
    children
  }: {
    title: string;
    open: boolean;
    confirmLabel: string;
    /** Shown on the confirm button while the act runs ("Deleting…"). */
    busyLabel?: string;
    confirmAriaLabel?: string;
    icon?: IconProp;
    busy?: boolean;
    onCancel: () => void;
    onConfirm: () => void;
    children: Snippet;
  } = $props();
</script>

<Modal {title} {open} onClose={onCancel}>
  <div class="-mt-2 text-sm text-text-secondary">{@render children()}</div>
  <div class="mt-5 flex justify-end gap-2">
    <button
      type="button"
      disabled={busy}
      class="rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:text-text-primary disabled:opacity-50"
      onclick={onCancel}>Cancel</button
    >
    <button
      type="button"
      aria-label={confirmAriaLabel}
      disabled={busy}
      class="inline-flex items-center gap-1 rounded-md bg-action-destructive px-3 py-1.5 text-sm text-action-fg disabled:cursor-not-allowed disabled:opacity-50"
      onclick={onConfirm}
    >
      {#if Icon}<Icon size={14} strokeWidth={2} />{/if}
      {busy && busyLabel ? busyLabel : confirmLabel}
    </button>
  </div>
</Modal>
