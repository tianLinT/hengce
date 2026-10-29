import { readFile, readdir } from 'node:fs/promises';
import { resolve } from 'node:path';

const outputDir = resolve(process.cwd(), 'dist');
const html = await readFile(resolve(outputDir, 'index.html'), 'utf8');
const eagerAssets = [...html.matchAll(/<(?:script|link)\b[^>]+(?:src|href)=["']([^"']+)["']/gi)]
  .map((match) => match[1]);
const forbiddenEagerChunks = eagerAssets.filter((asset) => /vendor-(?:charts|editor)-/i.test(asset));

if (forbiddenEagerChunks.length > 0) {
  throw new Error(`首屏禁止预加载图表或编辑器大包：${forbiddenEagerChunks.join(', ')}`);
}

const jsChunks = await readdir(resolve(outputDir, 'js'));
for (const prefix of ['vendor-charts-', 'vendor-editor-']) {
  if (!jsChunks.some((file) => file.startsWith(prefix))) {
    throw new Error(`构建产物缺少独立按需块：${prefix}`);
  }
}

console.log(`首屏按需加载校验通过：${eagerAssets.length} 个入口资源未包含图表或编辑器大包。`);
