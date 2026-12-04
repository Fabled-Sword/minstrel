import { onMount } from 'svelte';
import { errMessage } from '#lib/api/errors.js';
import { pushToast } from '#lib/stores/toast.svelte.js';

// The load → edit → save cycle every admin settings card runs: fetch the
// stored settings when the card mounts, hold an editable copy, say when the copy differs, save it
// and adopt what the server stored, and toast the outcome. A failed save
// toasts the server's reason (errMessage), so a refused value says why.

export type SettingsForm<S, F> = {
  /** The settings as the server last returned them; null until loaded. */
  readonly saved: S | null;
  /** The editable copy; bind inputs to it. Null until loaded. */
  form: F | null;
  readonly loadError: boolean;
  readonly saving: boolean;
  /** Whether the form differs from what is stored. */
  readonly dirty: boolean;
  load(): Promise<void>;
  save(): Promise<void>;
};

export function createSettingsForm<S, F = S>(opts: {
  load: () => Promise<S>;
  save: (form: F) => Promise<S>;
  /** The editable copy of stored settings. Default: a shallow copy. */
  toForm?: (saved: S) => F;
  /** Default: the form differs from toForm(saved), compared as JSON. */
  isDirty?: (saved: S, form: F) => boolean;
  /** Checked before a save; false leaves the form as it is, unsent. */
  canSave?: (form: F) => boolean;
  savedMessage: string | ((saved: S) => string);
  /** The toast when a save fails with no message of its own. */
  failMessage?: string;
  onSaved?: (saved: S) => void | Promise<void>;
}): SettingsForm<S, F> {
  const toForm = opts.toForm ?? ((s: S) => ({ ...(s as object) }) as F);
  const isDirty =
    opts.isDirty ?? ((s: S, f: F) => JSON.stringify(toForm(s)) !== JSON.stringify(f));

  let saved = $state<S | null>(null);
  let form = $state<F | null>(null);
  let loadError = $state(false);
  let saving = $state(false);
  const dirty = $derived(saved !== null && form !== null && isDirty(saved, form));

  function adopt(s: S) {
    saved = s;
    form = toForm(s);
  }

  async function load() {
    try {
      adopt(await opts.load());
      loadError = false;
    } catch {
      loadError = true;
    }
  }

  async function save() {
    if (form === null || (opts.canSave && !opts.canSave(form))) return;
    saving = true;
    try {
      const s = await opts.save($state.snapshot(form) as F);
      adopt(s);
      pushToast(typeof opts.savedMessage === 'function' ? opts.savedMessage(s) : opts.savedMessage);
      await opts.onSaved?.(s);
    } catch (e) {
      pushToast(errMessage(e, opts.failMessage), 'error');
    } finally {
      saving = false;
    }
  }

  onMount(() => {
    void load();
  });

  return {
    get saved() { return saved; },
    get form() { return form; },
    set form(v) { form = v; },
    get loadError() { return loadError; },
    get saving() { return saving; },
    get dirty() { return dirty; },
    load,
    save
  };
}
