<script lang="ts">
  // One thing waiting on an admin, as a row in a list of them: what it is,
  // how long it has waited, and Open. Admin's Overview and the Collection
  // list their queues with it.
  let {
    href,
    text,
    when,
    error = false,
    testid = 'needs-you'
  }: {
    href: string;
    text: string;
    /** How long it has waited, already worded: "oldest 3 days ago". */
    when?: string;
    /** A failure rather than a queue, drawn in the error colour. */
    error?: boolean;
    testid?: string;
  } = $props();
</script>

<li data-testid={testid}>
  <a {href} class="flex flex-wrap items-baseline gap-x-3 gap-y-1 px-4 py-3 hover:bg-surface-hover">
    <span class="text-sm {error ? 'text-error-fg' : 'text-text-primary'}">{text}</span>
    {#if when}
      <span class="text-xs text-text-muted">{when}</span>
    {/if}
    <span class="ml-auto text-sm text-accent-fg">Open</span>
  </a>
</li>
