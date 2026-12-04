<script lang="ts">
  import SectionLayout from '#lib/components/SectionLayout.svelte';
  import SectionRail, { type RailItem } from '#lib/components/SectionRail.svelte';

  let { children } = $props<{ children: import('svelte').Snippet }>();

  // Admin: one page per section down a left rail, as Settings and
  // the Collection are, so the sections sit in the same place everywhere
  // and fit a phone. The library's health queues are under Collection.
  const items: RailItem[] = [
    { href: '/admin', label: 'Overview', exact: true },
    { href: '/admin/library', label: 'Library' },
    { href: '/admin/metadata', label: 'Metadata sources' },
    { href: '/admin/email', label: 'Email & network' },
    { href: '/admin/users', label: 'Users' },
    { href: '/admin/backups', label: 'Backups' },
    { href: '/admin/diagnostics', label: 'Diagnostics' },
    { href: '/admin/tuning', label: 'Tuning' }
  ];
</script>

<SectionLayout title="Admin">
  {#snippet rail()}
    <SectionRail label="Admin sections" {items} />
  {/snippet}
  {@render children?.()}
</SectionLayout>
