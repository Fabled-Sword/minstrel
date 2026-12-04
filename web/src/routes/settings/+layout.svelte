<script lang="ts">
  import SectionLayout from '#lib/components/SectionLayout.svelte';
  import SectionRail from '#lib/components/SectionRail.svelte';

  let { children } = $props<{ children: import('svelte').Snippet }>();

  // Settings: one page per section down a left rail, laid out as
  // the Collection is. Account is first and is where /settings lands. The
  // admin's settings are a separate area (/admin) a listener never sees.
  const items = [
    { href: '/settings/account', label: 'Account' },
    { href: '/settings/playback', label: 'Playback' },
    { href: '/settings/appearance', label: 'Appearance' },
    { href: '/settings/notifications', label: 'Notifications' },
    { href: '/settings/connections', label: 'Connections' },
    { href: '/settings/about', label: 'About' }
  ];
</script>

<SectionLayout title="Settings">
  {#snippet rail()}
    <SectionRail label="Settings sections" {items} />
  {/snippet}
  {@render children?.()}
</SectionLayout>
