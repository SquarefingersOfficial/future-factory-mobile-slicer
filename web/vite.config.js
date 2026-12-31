import { defineConfig } from 'vite'

// Output lands in dist/web (committed), bundled as "web/" into the Android assets and the iOS app bundle.
// Stable file names keep git diffs small. Rebuild after editing src/: `npm run build`.
export default defineConfig({
  base: './',
  worker: {
    format: 'es',
    rolldownOptions: { output: { entryFileNames: 'assets/edges.worker.js' } },
  },
  build: {
    outDir: 'dist/web',
    emptyOutDir: true,
    target: 'es2020',
    assetsInlineLimit: 0,
    modulePreload: false,
    chunkSizeWarningLimit: 1000,
    rolldownOptions: {
      output: { entryFileNames: 'assets/plate.js' },
    },
  },
})
