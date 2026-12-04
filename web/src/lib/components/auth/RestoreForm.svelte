<script lang="ts">
  import { restoreBackup, type RestoreResult } from '#lib/auth/store.svelte.js';
  import { errCode } from '#lib/api/errors.js';
  import { plural } from '#lib/utils/plural.js';

  // A new server can start from a backup instead of a new admin account. It
  // asks for the same setup token as the first account, since the backup's
  // admins become this server's.

  let file = $state<File | null>(null);
  let setupToken = $state('');
  let restoring = $state(false);
  let error = $state<string | null>(null);
  let done = $state<RestoreResult | null>(null);

  function messageFor(code: string): string {
    switch (code) {
      case 'setup_token_invalid':
        return "That setup token doesn't match. Copy it from the server log; it changes each time the server restarts.";
      case 'not_a_backup':
        return "That file isn't a Minstrel backup. Choose a minstrel-….tar file from the backup's database folder.";
      case 'newer_backup':
        return 'That backup was made by a newer Minstrel. Update this server first, then restore it.';
      case 'not_empty':
        return 'This server already has accounts, so it can’t take a backup.';
      case 'too_large':
        return 'That file is larger than a backup can be.';
      default:
        return 'The restore failed. Please try again.';
    }
  }

  async function handleSubmit(e: SubmitEvent) {
    e.preventDefault();
    if (restoring || !file) return;
    error = null;
    restoring = true;
    try {
      done = await restoreBackup(file, setupToken.trim());
    } catch (err: unknown) {
      error = messageFor(errCode(err));
    } finally {
      restoring = false;
    }
  }

  const field = 'w-full rounded border border-border bg-background px-3 py-2 outline-hidden focus:border-accent';
</script>

{#if done}
  <div class="space-y-3" role="status" data-testid="restore-done">
    <p class="text-sm text-text-primary">
      Restored {plural(done.accounts, 'account', 'accounts')}.
      {done.restarting
        ? 'Minstrel is restarting to load them; in a few seconds, sign in with the password you had.'
        : 'Sign in with the password you had.'}
    </p>
    <p class="text-sm text-text-secondary">
      The library scan finds each music file and fetches the artwork and tags again.
    </p>
    <p class="text-sm text-text-secondary">
      Subsonic apps are signed out: each person makes a new Subsonic password, and saves their
      ListenBrainz token again, in Settings › Connections.
    </p>
    <a href="/login" class="block w-full rounded bg-accent px-3 py-2 text-center font-medium text-background">Sign in</a>
  </div>
{:else}
  <form class="space-y-4" onsubmit={handleSubmit}>
    <label class="block">
      <span class="mb-1 block text-sm text-text-secondary">Backup file</span>
      <input
        type="file"
        accept=".tar,application/x-tar"
        class="{field} text-sm"
        onchange={(e) => (file = (e.currentTarget as HTMLInputElement).files?.[0] ?? null)}
      />
      <span class="mt-1 block text-xs text-text-secondary">
        A minstrel-….tar file from the backup's database folder. Copy the music back into the library folder first.
      </span>
    </label>
    <label class="block">
      <span class="mb-1 block text-sm text-text-secondary">Setup token</span>
      <input type="text" autocomplete="off" spellcheck="false" required class="{field} font-mono" bind:value={setupToken} />
      <span class="mt-1 block text-xs text-text-secondary">Printed in the server log (look for "setup_token").</span>
    </label>
    <button
      type="submit"
      class="w-full rounded bg-accent px-3 py-2 font-medium text-background disabled:opacity-60"
      aria-busy={restoring ? 'true' : undefined}
      disabled={restoring || !file}
    >
      {restoring ? 'Restoring…' : 'Restore'}
    </button>
    {#if error}
      <p role="alert" class="text-sm text-danger">{error}</p>
    {/if}
  </form>
{/if}
