import errorCopyJson from '../styles/error-copy.json';

export const ERROR_COPY: Readonly<Record<string, string>> = errorCopyJson;

/** The fixed copy for a known error code, or undefined for any other code,
    so a form can fall back to its own wording. */
export function knownCopy(code: string | null | undefined): string | undefined {
  return code && code !== 'unknown' ? ERROR_COPY[code] : undefined;
}
