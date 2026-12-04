<script lang="ts">
  import { pageTitle } from '#lib/branding.js';
  import BackupPanel from '#lib/components/admin/BackupPanel.svelte';

  // Admin › Backups: Minstrel's own nightly backup, where it goes, and how
  // the latest runs went.
</script>

<svelte:head><title>{pageTitle('Admin · Backups')}</title></svelte:head>

<h2 class="sr-only">Backups</h2>

<BackupPanel />
