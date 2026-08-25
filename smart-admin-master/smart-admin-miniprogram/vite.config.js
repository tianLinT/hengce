import { defineConfig } from 'vite';
import uni from '@dcloudio/vite-plugin-uni';

export default defineConfig(({ mode }) => ({
  plugins: [uni()],
  esbuild: ['production', 'experience'].includes(mode)
    ? { drop: ['console', 'debugger'] }
    : undefined,
}));
