import { describe, expect, test, vi } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/svelte';
import { createRawSnippet } from 'svelte';
import ConfirmModal from './ConfirmModal.svelte';
import { offendingSources } from '#lib/testing/sourceGuard.js';

const body = createRawSnippet(() => ({ render: () => `<span>Its songs stay in your library.</span>` }));

// The children Snippet isn't inferable through testing-library's render.
// eslint-disable-next-line @typescript-eslint/no-explicit-any
type AnyProps = any;

function show(extra: Record<string, unknown> = {}) {
  const onCancel = vi.fn();
  const onConfirm = vi.fn();
  render(ConfirmModal, {
    props: {
      title: 'Delete this playlist?',
      open: true,
      confirmLabel: 'Delete',
      onCancel,
      onConfirm,
      children: body,
      ...extra
    } as AnyProps
  });
  return { onCancel, onConfirm };
}

describe('ConfirmModal', () => {
  test('says what goes, and acts only on the confirm button', async () => {
    const { onCancel, onConfirm } = show();
    expect(screen.getByRole('dialog', { name: 'Delete this playlist?' })).toBeInTheDocument();
    expect(screen.getByText('Its songs stay in your library.')).toBeInTheDocument();
    await fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(onCancel).toHaveBeenCalledOnce();
    expect(onConfirm).not.toHaveBeenCalled();
    await fireEvent.click(screen.getByRole('button', { name: 'Delete' }));
    expect(onConfirm).toHaveBeenCalledOnce();
  });

  test('the confirm button wears the destructive action colour, not the error colour', () => {
    show();
    const confirm = screen.getByRole('button', { name: 'Delete' });
    expect(confirm.className).toContain('bg-action-destructive');
  });

  test('while the act runs, both buttons are off and the confirm says so', () => {
    show({ busy: true, busyLabel: 'Deleting…' });
    expect(screen.getByRole('button', { name: 'Deleting…' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Cancel' })).toBeDisabled();
  });
});

// Asking before an act that can't be undone goes through ConfirmModal, and an
// error goes to a toast. The browser's own confirm() and alert() boxes look
// like neither app and can't be styled or tested, so no page calls them.
const NATIVE = /(?<![\w.])(?:window\.)?(?:confirm|alert)\(/;

describe('native dialogs', () => {
  test('no page calls the browser confirm() or alert()', () => {
    expect(offendingSources([NATIVE])).toEqual([]);
  });
});
