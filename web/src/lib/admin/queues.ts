import { plural } from '#lib/utils/plural.js';
import type { AdminQueue, AdminSummary } from '#lib/api/types.js';

// The queues that wait on an admin, in the order the Overview lists
// them. The rails and the Overview read the same list, so a queue that
// needs you is counted the same in every place. Every one of them is a
// library health queue, worked under Collection.
export type QueueKey = keyof AdminSummary;

export type QueueDef = {
  key: QueueKey;
  href: string;
  // How the Overview names a count of them: "2 tracks need a file".
  one: string;
  many: string;
  // How the Overview's healthy line names an empty one: "no tracks waiting for a file".
  none: string;
};

export const QUEUES: QueueDef[] = [
  { key: 'reports', href: '/collection/reports', one: 'broken track reported', many: 'broken tracks reported', none: 'reports' },
  { key: 'duplicates', href: '/collection/duplicates', one: 'set of duplicates to review', many: 'sets of duplicates to review', none: 'duplicates' },
  { key: 'suspect', href: '/collection/suspect-sources', one: 'track from a suspect source', many: 'tracks from suspect sources', none: 'suspect sources' },
  { key: 'missing', href: '/collection/missing', one: 'track needs a file', many: 'tracks need a file', none: 'tracks waiting for a file' }
];

export function countOf(summary: AdminSummary | undefined, key: QueueKey): number {
  return (summary?.[key] as AdminQueue | undefined)?.count ?? 0;
}

export function queueLabel(def: QueueDef, n: number): string {
  return plural(n, def.one, def.many);
}
