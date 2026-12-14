// copyText puts text on the clipboard and says whether it got there.
//
// navigator.clipboard exists only on a secure origin, and a self-hosted
// server is often reached over plain http on a home network, where it is
// undefined. So a failed or missing Clipboard API falls back to the copy
// command on a hidden textarea, which browsers still honour there. If that
// fails too and the value is on the page, `shown` is selected so a press of
// Ctrl+C or a long-press copies it.
//
// Every Copy button goes through here. Don't call navigator.clipboard directly.
export async function copyText(text: string, shown?: Element | null): Promise<boolean> {
  if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch {
      // Denied or unfocused: try the copy command below.
    }
  }
  if (copyByCommand(text)) return true;
  if (shown) select(shown);
  return false;
}

function copyByCommand(text: string): boolean {
  if (typeof document === 'undefined' || typeof document.execCommand !== 'function') return false;
  const focused = document.activeElement as HTMLElement | null;
  const box = document.createElement('textarea');
  box.value = text;
  box.readOnly = true;
  box.setAttribute('aria-hidden', 'true');
  box.style.position = 'fixed';
  box.style.top = '0';
  box.style.left = '-9999px';
  document.body.appendChild(box);
  box.select();
  let ok = false;
  try {
    ok = document.execCommand('copy');
  } catch {
    ok = false;
  }
  box.remove();
  focused?.focus?.();
  return ok;
}

// select highlights a shown value: an input or textarea by its own selection,
// any other element by a range over its contents. A disabled input can't be
// selected, so a shown value sits in a readonly one.
function select(el: Element) {
  if (el instanceof HTMLInputElement || el instanceof HTMLTextAreaElement) {
    el.focus();
    el.select();
    return;
  }
  const range = document.createRange();
  range.selectNodeContents(el);
  const sel = window.getSelection();
  sel?.removeAllRanges();
  sel?.addRange(range);
}
