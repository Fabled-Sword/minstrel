// Helpers for source guards: tests that read the web app's own source to
// assert a shape is absent (a hand-written count label, a native confirm()).
// Test-only; nothing in the app imports this.
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { dirname, join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';

/** web/src. */
export const SRC = join(dirname(fileURLToPath(import.meta.url)), '../..');

/**
 * Comments describe the forbidden shape; strip them before asserting its
 * absence, or the prose explaining a rule trips the check that enforces it.
 */
export const stripComments = (s: string): string =>
  s.replace(/<!--[\s\S]*?-->/g, '').replace(/^\s*\/\/.*$/gm, '');

/** Every .svelte and .ts file under web/src, tests left out. */
export function appSources(dir: string = SRC): string[] {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    if (statSync(path).isDirectory()) return appSources(path);
    return /\.(svelte|ts)$/.test(name) && !/\.test\.ts$/.test(name) ? [path] : [];
  });
}

/**
 * The app files, relative to web/src, whose source (comments stripped)
 * matches any of patterns. Throws if the walk finds almost nothing, so a
 * wrong root can't pass as "no offenders".
 */
export function offendingSources(patterns: RegExp[]): string[] {
  const all = appSources();
  if (all.length < 100) throw new Error(`source guard found only ${all.length} files under ${SRC}`);
  return all
    .filter((path) => {
      const text = stripComments(readFileSync(path, 'utf8'));
      return patterns.some((re) => re.test(text));
    })
    .map((path) => relative(SRC, path));
}
