<script lang="ts">
  import { pageTitle } from '#lib/branding.js';
  import RecommendationMetrics from '#lib/components/RecommendationMetrics.svelte';
</script>

<svelte:head><title>{pageTitle('Your listening')}</title></svelte:head>

<div class="max-w-4xl">
  <RecommendationMetrics />
</div>
