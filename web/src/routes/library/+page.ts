import { redirect } from '@sveltejs/kit';

// /library has no content of its own — the tab bar (in +layout.svelte)
// always renders the active sub-page. Bare hits go to the default tab
// (Artists, matching Android's LibraryScreen default). 308 = permanent
// + preserve method, so SPA navigations and direct loads behave the same.
//
// A universal load (+page.ts), not +page.server.ts: the app is
// adapter-static with ssr=false (see +layout.ts), so a server load never
// runs.
export const load = () => {
  throw redirect(308, '/library/artists');
};
