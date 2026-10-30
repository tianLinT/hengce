import { readFile, readdir, stat } from 'node:fs/promises';
import { resolve } from 'node:path';
import { gzipSync } from 'node:zlib';

const outputDir = resolve(process.cwd(), 'dist');
const html = await readFile(resolve(outputDir, 'index.html'), 'utf8');
const eagerAssets = [...html.matchAll(/<(?:script|link)\b[^>]+(?:src|href)=["']([^"']+)["']/gi)]
  .map((match) => match[1]);
const forbiddenEagerChunks = eagerAssets.filter((asset) => /vendor-(?:charts|editor)-/i.test(asset));
const deferredOnlyChunks = eagerAssets.filter((asset) => /vendor-lodash-(?!es-)|(?:side|side-expand|top)-layout-|smart-keep-alive-/i.test(asset));

if (forbiddenEagerChunks.length > 0) {
  throw new Error(`首屏禁止预加载图表或编辑器大包：${forbiddenEagerChunks.join(', ')}`);
}
if (deferredOnlyChunks.length > 0) {
  throw new Error(`首屏禁止预加载完整 Lodash 或后台布局：${deferredOnlyChunks.join(', ')}`);
}

const eagerJsAssets = eagerAssets.filter((asset) => /\/js\/[^?]+\.js$/i.test(asset));
let eagerRawBytes = 0;
let eagerGzipBytes = 0;
let antdRawBytes = 0;
for (const asset of eagerJsAssets) {
  const assetPath = resolve(outputDir, asset.replace(/^\/admin\//, '').replace(/^\//, ''));
  const content = await readFile(assetPath);
  eagerRawBytes += (await stat(assetPath)).size;
  eagerGzipBytes += gzipSync(content, { level: 6 }).length;
  if (/vendor-antd-/i.test(asset)) antdRawBytes += content.length;
}

const limits = {
  eagerRawBytes: 3_100_000,
  eagerGzipBytes: 800_000,
  antdRawBytes: 2_450_000,
};
if (eagerRawBytes > limits.eagerRawBytes) throw new Error(`首屏 JS 原始体积超限：${eagerRawBytes} > ${limits.eagerRawBytes}`);
if (eagerGzipBytes > limits.eagerGzipBytes) throw new Error(`首屏 JS gzip 体积超限：${eagerGzipBytes} > ${limits.eagerGzipBytes}`);
if (antdRawBytes > limits.antdRawBytes) throw new Error(`首屏 Ant Design 体积超限：${antdRawBytes} > ${limits.antdRawBytes}`);

const jsChunks = await readdir(resolve(outputDir, 'js'));
for (const prefix of ['vendor-charts-', 'vendor-editor-']) {
  if (!jsChunks.some((file) => file.startsWith(prefix))) {
    throw new Error(`构建产物缺少独立按需块：${prefix}`);
  }
}

console.log(`首屏按需加载校验通过：${eagerAssets.length} 个入口资源，JS ${(eagerRawBytes / 1024).toFixed(1)} KiB，gzip ${(eagerGzipBytes / 1024).toFixed(1)} KiB。`);
