<script lang="ts" generics="V extends string | number">
  // A one-of-N choice as a row of joined buttons: Theme, Volume
  // leveling, Target loudness. Each option is a real radio, so it is
  // reachable by keyboard and named by its own text.

  let {
    name,
    label,
    options,
    value,
    onchange
  }: {
    name: string;
    label: string;
    options: { value: V; label: string }[];
    value: V;
    onchange: (v: V) => void;
  } = $props();
</script>

<div role="radiogroup" aria-label={label} class="inline-flex overflow-hidden rounded-md border border-border">
  {#each options as o, i (o.value)}
    <label
      class="flex cursor-pointer items-center px-3 py-1.5 text-sm transition-colors has-[:focus-visible]:ring-2 has-[:focus-visible]:ring-accent has-[:focus-visible]:ring-inset
             {i > 0 ? 'border-l border-border' : ''}
             {value === o.value ? 'bg-action-secondary text-action-fg' : 'text-text-primary hover:bg-surface-hover'}"
    >
      <input
        type="radio"
        {name}
        value={o.value}
        checked={value === o.value}
        onchange={() => onchange(o.value)}
        class="sr-only"
      />
      <span class="whitespace-nowrap tabular-nums">{o.label}</span>
    </label>
  {/each}
</div>
