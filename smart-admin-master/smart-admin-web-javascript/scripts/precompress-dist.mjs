import { readdir, readFile, writeFile } from 'node:fs/promises';
import { extname, join, resolve } from 'node:path';
import { gzipSync } from 'node:zlib';

const outputDir = resolve(process.cwd(), 'dist');
const compressible = new Set(['.js', '.css', '.json', '.svg', '.html']);
const minimumBytes = 1024;
let sourceBytes = 0;
let compressedBytes = 0;
let fileCount = 0;

async function walk(directory) {
  const entries = await readdir(directory, { withFileTypes: true });
  for (const entry of entries) {
    const fullPath = join(directory, entry.name);
    if (entry.isDirectory()) {
      await walk(fullPath);
      continue;
    }
    if (!compressible.has(extname(entry.name).toLowerCase()) || entry.name.endsWith('.gz')) continue;
    const content = await readFile(fullPath);
    if (content.length < minimumBytes) continue;
    const compressed = gzipSync(content, { level: 9 });
    if (compressed.length >= content.length) continue;
    await writeFile(`${fullPath}.gz`, compressed);
    sourceBytes += content.length;
    compressedBytes += compressed.length;
    fileCount += 1;
  }
}

await walk(outputDir);
console.log(`已生成 ${fileCount} 个 gzip 静态资源：${(sourceBytes / 1024).toFixed(1)} KiB -> ${(compressedBytes / 1024).toFixed(1)} KiB。`);
