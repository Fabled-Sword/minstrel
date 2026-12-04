import { redirect } from '@sveltejs/kit';

// /playlists (the list) redirects to /library/playlists. The detail route
// /playlists/[id]
// still lives here at /routes/playlists/[id]/+page.svelte — that URL
// matches the server API shape and is unchanged.
// 308 = permanent + preserve method; old bookmarks land on the new URL.
//
// A universal load (+page.ts), not +page.server.ts: the app is
// adapter-static with ssr=false (see +layout.ts), so a server load never
// runs.
export const load = () => {
  throw redirect(308, '/library/playlists');
};
