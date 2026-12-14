<script lang="ts">
  // A credential the server keeps and never sends back: an API key or a
  // password. The box holds a new value for the card's own Save to send, and
  // is empty while a saved one is kept. Remove takes the saved one away at
  // once, so a key that was pasted by mistake, or belongs to an account
  // that's gone, doesn't have to stay.
  //
  // `remove` does the request and reports its own failure; the button is busy
  // until it settles.

  let {
    id,
    label,
    has,
    value = $bindable(''),
    remove,
    noun = 'key',
    placeholder,
    disabled = false,
    class: cls = 'w-56'
  }: {
    id?: string;
    // The box's accessible name, when no visible label names it.
    label?: string;
    // Whether a value is saved now.
    has: boolean;
    value?: string;
    remove: () => Promise<unknown>;
    noun?: 'key' | 'password';
    placeholder?: string;
    disabled?: boolean;
    class?: string;
  } = $props();

  let removing = $state(false);

  async function onRemove() {
    removing = true;
    try {
      await remove();
    } finally {
      removing = false;
    }
  }
</script>

<div class="flex flex-wrap items-center gap-2">
  <input
    {id}
    type="password"
    autocomplete="new-password"
    spellcheck="false"
    aria-label={label}
    bind:value
    {disabled}
    placeholder={placeholder ?? (has ? `${noun === 'key' ? 'Key' : 'Password'} saved · leave empty to keep it` : `Paste the ${noun}`)}
    class="{cls} max-w-full rounded-md border border-border bg-background px-3 py-1.5 font-mono text-sm"
  />
  {#if has}
    <button
      type="button"
      disabled={disabled || removing}
      onclick={onRemove}
      class="rounded-md border border-border px-3 py-1.5 text-sm text-text-secondary hover:bg-surface-hover hover:text-text-primary disabled:opacity-50"
      >{removing ? 'Removing…' : 'Remove'}</button
    >
  {/if}
</div>
