<script lang="ts" module>
  import type { LucideIcon } from '@lucide/svelte';

  // A Lucide icon: @lucide/svelte ships Svelte 5 components taking Lucide's
  // props (size, strokeWidth, class).
  export type IconProp = LucideIcon;
</script>

<script lang="ts">
  let {
    icon,
    label,
    onclick,
    disabled = false,
    danger = false,
    title,
  }: {
    /** Lucide icon component (or any Svelte class-component matching the Lucide signature). */
    icon: IconProp;
    label: string;
    onclick?: () => void;
    disabled?: boolean;
    /** Renders in oxblood for destructive actions ("Remove from library"). */
    danger?: boolean;
    /** Tooltip text — used to explain disabled state ("Coming with playlists"). */
    title?: string;
  } = $props();

  const Icon = $derived(icon);

  function fire() {
    if (disabled || !onclick) return;
    onclick();
  }
</script>

<button
  type="button"
  role="menuitem"
  aria-disabled={disabled}
  {title}
  onclick={fire}
  class="flex w-full items-center gap-2 rounded px-2 py-1.5 text-sm
         {disabled ? 'cursor-not-allowed text-text-muted' : 'text-text-primary hover:bg-surface-hover'}
         {danger && !disabled ? 'text-action-destructive' : ''}"
>
  <Icon size={14} strokeWidth={1} />
  {label}
</button>
