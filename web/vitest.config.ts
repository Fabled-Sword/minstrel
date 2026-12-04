import { sveltekit } from '@sveltejs/kit/vite';
import { svelteTesting } from '@testing-library/svelte/vite';
import { configDefaults, defineConfig } from 'vitest/config';
import { kitOptions } from './vite.config.ts';

export default defineConfig({
  plugins: [sveltekit(kitOptions), svelteTesting()],
  test: {
    environment: 'jsdom',
    include: ['src/**/*.test.ts', 'src/**/*.svelte.test.ts', 'scripts/**/*.test.js'],
    exclude: [...configDefaults.exclude],
    setupFiles: ['./vitest.setup.ts']
  }
});
