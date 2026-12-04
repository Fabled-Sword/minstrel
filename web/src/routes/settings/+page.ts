import { redirect } from '@sveltejs/kit';

// /settings has no page of its own: it opens on Account, the first section.
// A universal load, as the app is adapter-static with ssr off.
export const load = () => {
  throw redirect(308, '/settings/account');
};
