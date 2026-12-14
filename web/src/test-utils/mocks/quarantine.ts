// Default empty-quarantine mock for #lib/api/quarantine. The
// dominant shape across 9 test files: empty list + spy mutations.
//
// Usage:
//   vi.mock('#lib/api/quarantine.js', () => emptyQuarantineMock());
//
// Tests that assert on per-row state (FlagPopover, playlist tests)
// keep custom mocks inline.

import { vi } from 'vitest';

export function emptyQuarantineMock() {
  return {
    flagTrack: vi.fn().mockResolvedValue({}),
    unflagTrack: vi.fn().mockResolvedValue(undefined),
    listMyQuarantine: vi.fn().mockResolvedValue([]),
    createMyQuarantineQuery: () =>
      ({ data: [], isPending: false, isError: false })
  };
}
