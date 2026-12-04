import { describe, expect, test } from 'vitest';
import { errCode, errMessage } from './errors';
import { ERROR_COPY } from './error-copy';

describe('errCode', () => {
  test.each([
    ['an error with a code', { code: 'foo' }, 'foo'],
    ['null', null, 'unknown'],
    ['undefined', undefined, 'unknown'],
    ['a string', 'boom', 'unknown'],
    ['a number', 42, 'unknown'],
    ['an object with no code', { message: 'hi' }, 'unknown']
  ])('%s', (_label, err, want) => {
    expect(errCode(err)).toBe(want);
  });
});

describe('errMessage', () => {
  test('a known code reads as its copy, and an unknown one as the general copy', () => {
    expect(errMessage({ code: 'track_not_found' })).toBe(ERROR_COPY.track_not_found);
    expect(errMessage({ code: 'definitely_not_a_real_code_xyz' })).toBe(ERROR_COPY.unknown);
  });

  // A form names what failed in its own words when the server's code has no
  // copy of its own; a known code still says the specific thing.
  test("an unknown code reads as the caller's own wording", () => {
    expect(errMessage({ code: 'definitely_not_a_real_code_xyz' }, "Couldn't save.")).toBe("Couldn't save.");
    expect(errMessage(null, "Couldn't save.")).toBe("Couldn't save.");
    expect(errMessage({ code: 'track_not_found' }, "Couldn't save.")).toBe(ERROR_COPY.track_not_found);
  });
});

describe('errMessage detail codes', () => {
  const detail =
    'Minstrel runs as uid 1000, gid 1000 and cannot delete from /music/A (read-only file system). ' +
    'The library mount must be writable by that user. Nothing was deleted.';

  test('library_not_writable appends the server message to the copy', () => {
    expect(errMessage({ code: 'library_not_writable', message: detail })).toBe(
      `${ERROR_COPY.library_not_writable} ${detail}`
    );
  });

  test('file_delete_failed appends the server message to the copy', () => {
    const msg = 'Could not delete /music/A/01.mp3 (input/output error). Nothing was deleted.';
    expect(errMessage({ code: 'file_delete_failed', message: msg })).toBe(
      `${ERROR_COPY.file_delete_failed} ${msg}`
    );
  });

  test('a detail code with no message shows the copy alone', () => {
    expect(errMessage({ code: 'library_not_writable' })).toBe(ERROR_COPY.library_not_writable);
    expect(errMessage({ code: 'library_not_writable', message: '  ' })).toBe(
      ERROR_COPY.library_not_writable
    );
  });

  test('invalid_setting appends the field and range the server names', () => {
    const msg = 'fingerprint setting out of range: chromaprint_length_sec must be 30-600';
    expect(errMessage({ code: 'invalid_setting', message: msg })).toBe(
      `${ERROR_COPY.invalid_setting} ${msg}`
    );
  });

  // Server messages are usually internal detail. Appending them for every code
  // would leak things like driver errors into toasts; this pins the scope.
  test('other codes never carry the server message', () => {
    expect(errMessage({ code: 'track_not_found', message: 'pgx: no rows in result set' })).toBe(
      ERROR_COPY.track_not_found
    );
  });
});
