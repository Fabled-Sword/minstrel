import { describe, expect, test } from 'vitest';
import { isPublicRoute } from './publicRoutes';

// The pages a signed-out visitor can reach. /register must stay public: an
// invite link lands there, and so does the first account of a new server.
// The reset flow is entered from an email link while signed out, so only the
// /reset-password/<token> sub-path is public, not /reset-password itself.
describe('isPublicRoute', () => {
  test.each([
    ['/login', true],
    ['/register', true],
    ['/forgot-password', true],
    ['/reset-password/abc-123', true],
    ['/reset-password/', true],
    ['/reset-password', false],
    ['/login/extra', false],
    ['/loginx', false],
    ['/', false],
    ['/admin/users', false],
    ['/settings', false]
  ])('%s → %s', (path, want) => {
    expect(isPublicRoute(path)).toBe(want);
  });
});
