<script lang="ts">
  import SectionRail from '#lib/components/SectionRail.svelte';
  import { countOf } from '#lib/admin/queues.js';
  import type { AdminSummary } from '#lib/api/types.js';

  // The Collection's sections, down the left: the overview first, then the
  // library's health queues. Their counts come from the admin summary and are
  // accented, as they wait on a person. Needs a file counts tracks.

  let { summary }: { summary?: AdminSummary } = $props();

  const items = $derived([
    { href: '/collection', label: 'Overview', exact: true },
    { href: '/collection/reports', label: 'Reports', attention: countOf(summary, 'reports') },
    { href: '/collection/duplicates', label: 'Duplicates', attention: countOf(summary, 'duplicates') },
    { href: '/collection/suspect-sources', label: 'Suspect sources', attention: countOf(summary, 'suspect') },
    { href: '/collection/missing', label: 'Needs a file', attention: countOf(summary, 'missing') }
  ]);
</script>

<SectionRail label="Collection sections" {items} />
