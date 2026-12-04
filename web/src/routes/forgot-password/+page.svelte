<script lang="ts">
  import { pageTitle } from '#lib/branding.js';
  import { forgotPassword } from '#lib/auth/store.svelte.js';
  import { rateLimitMessage } from '#lib/api/client.js';

  let email = $state('');
  let submitted = $state(false);
  let submitting = $state(false);
  let throttled = $state<string | null>(null);

  async function onSubmit(e: SubmitEvent) {
    e.preventDefault();
    submitting = true;
    throttled = null;
    try {
      await forgotPassword(email);
      submitted = true;
    } catch (err) {
      // A throttled request says so: the server applies the limit whether
      // or not the email is registered, so it reveals nothing, and a
      // "check your inbox" for a mail that was never sent would mislead.
      // Every other failure is swallowed and shows the same success
      // message, mirroring the server's no-enumeration posture.
      throttled = rateLimitMessage(err);
      submitted = throttled === null;
    } finally {
      submitting = false;
    }
  }
</script>

<svelte:head><title>{pageTitle('Forgot password')}</title></svelte:head>

<main class="flex min-h-screen items-center justify-center bg-background text-text-primary">
  <div class="w-full max-w-sm rounded-lg border border-border bg-surface p-6 shadow-sm">
    <h1 class="mb-6 text-center font-display text-2xl font-medium">Forgot password</h1>

    {#if !submitted}
      <p class="mb-4 text-sm text-text-secondary">
        Enter your email. If an account uses it, you'll receive a reset link shortly.
      </p>
      <form class="space-y-4" onsubmit={onSubmit}>
        <label class="block">
          <span class="mb-1 block text-sm text-text-secondary">Email</span>
          <input
            id="email"
            type="email"
            required
            autocomplete="email"
            bind:value={email}
            class="w-full rounded border border-border bg-background px-3 py-2 outline-hidden focus:border-accent"
          />
        </label>
        <button
          type="submit"
          disabled={submitting}
          aria-busy={submitting ? 'true' : undefined}
          class="w-full rounded bg-accent px-3 py-2 font-medium text-background disabled:opacity-60"
        >
          {submitting ? 'Sending…' : 'Send reset link'}
        </button>
        {#if throttled}
          <p class="text-sm text-danger" role="alert">{throttled}</p>
        {/if}
      </form>
    {:else}
      <p class="text-sm text-text-primary">
        If your email is on file, you'll receive a reset link shortly.
        Check your inbox (and spam folder).
      </p>
    {/if}

    <p class="mt-4 text-center text-sm text-text-secondary">
      Remembered? <a href="/login" class="text-accent-fg hover:underline">Log in</a>
    </p>
  </div>
</main>
