import { afterEach, describe, expect, it, vi } from 'vitest';
import { copyText } from './clipboard';

// The Clipboard API is there on a secure origin and missing over plain http.
function setClipboard(writeText: ((t: string) => Promise<void>) | undefined) {
  Object.defineProperty(navigator, 'clipboard', {
    configurable: true,
    value: writeText ? { writeText } : undefined
  });
}

function setCopyCommand(result: boolean | undefined) {
  Object.defineProperty(document, 'execCommand', {
    configurable: true,
    writable: true,
    value: result === undefined ? undefined : vi.fn(() => result)
  });
}

afterEach(() => {
  vi.restoreAllMocks();
  window.getSelection()?.removeAllRanges();
  document.body.innerHTML = '';
});

describe('copyText', () => {
  it('uses the Clipboard API on a secure origin', async () => {
    const writeText = vi.fn(async () => {});
    setClipboard(writeText);
    setCopyCommand(false);

    expect(await copyText('token-1')).toBe(true);
    expect(writeText).toHaveBeenCalledWith('token-1');
    expect(document.execCommand).not.toHaveBeenCalled();
  });

  it('copies over plain http, where there is no Clipboard API', async () => {
    setClipboard(undefined);
    let copied = '';
    setCopyCommand(true);
    vi.mocked(document.execCommand).mockImplementation(() => {
      copied = document.querySelector('textarea')?.value ?? '';
      return true;
    });

    expect(await copyText('http://music.example.lan/playlists/1')).toBe(true);
    expect(copied).toBe('http://music.example.lan/playlists/1');
    expect(document.querySelector('textarea')).toBeNull();
  });

  it('falls back to the copy command when the Clipboard API refuses', async () => {
    setClipboard(async () => Promise.reject(new Error('denied')));
    setCopyCommand(true);

    expect(await copyText('x')).toBe(true);
    expect(document.execCommand).toHaveBeenCalledWith('copy');
  });

  it('selects the shown value when nothing can copy', async () => {
    setClipboard(undefined);
    setCopyCommand(false);
    const input = document.createElement('input');
    input.readOnly = true;
    input.value = 'invite-code';
    document.body.appendChild(input);

    expect(await copyText('invite-code', input)).toBe(false);
    expect(document.activeElement).toBe(input);
    expect(input.selectionStart).toBe(0);
    expect(input.selectionEnd).toBe('invite-code'.length);
  });

  it('selects the contents of a shown element that is not an input', async () => {
    setClipboard(undefined);
    setCopyCommand(undefined);
    const code = document.createElement('code');
    code.textContent = '/music/library';
    document.body.appendChild(code);

    expect(await copyText('/music/library', code)).toBe(false);
    expect(window.getSelection()?.getRangeAt(0).toString()).toBe('/music/library');
  });
});
