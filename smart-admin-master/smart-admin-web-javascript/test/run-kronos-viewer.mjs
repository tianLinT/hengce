// Isolated component test: no application config, backend, account, model or real data.
import { createServer } from 'vite';
import vue from '@vitejs/plugin-vue';
import { existsSync } from 'node:fs';
import { mkdir, mkdtemp, rm, writeFile } from 'node:fs/promises';
import { resolve, sep } from 'node:path';
import { spawn } from 'node:child_process';
const root = resolve(process.cwd()), output = resolve(root, '../artifacts/quant-ml/kronos-viewer-test');
await mkdir(output, { recursive: true });
const profile = await mkdtemp(resolve(output, 'profile-'));
const browser = ['C:/Program Files/Google/Chrome/Application/chrome.exe', 'C:/Program Files (x86)/Google/Chrome/Application/chrome.exe',
  'C:/Program Files/Microsoft/Edge/Application/msedge.exe'].find(existsSync);
if (!browser) throw new Error('未找到测试Chrome/Edge，不安装新浏览器。');
const server = await createServer({ configFile: false, envFile: false, root, plugins: [vue()],
  cacheDir: resolve(output, 'vite-cache'), logLevel: 'error', server: { host: '127.0.0.1', port: 0 } });
try {
  await server.listen();
  const { port } = server.httpServer.address();
  const result = await new Promise((done, fail) => {
    const child = spawn(browser, ['--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check', '--disable-extensions',
      `--user-data-dir=${profile}`, '--window-size=1440,2000', '--virtual-time-budget=15000', '--dump-dom',
      `--screenshot=${resolve(output, 'viewer.png')}`, `http://127.0.0.1:${port}/test/kronos-viewer.html`], { stdio: ['ignore', 'pipe', 'pipe'] });
    let stdout = '', stderr = '';
    const timer = setTimeout(() => { child.kill(); fail(new Error('隔离查看器测试超时')); }, 50000);
    child.stdout.on('data', (value) => { stdout += value; }); child.stderr.on('data', (value) => { stderr += value; });
    child.once('error', (error) => { clearTimeout(timer); fail(error); });
    child.once('close', (code) => { clearTimeout(timer); done({ stdout, stderr, code }); });
  });
  await writeFile(resolve(output, 'result.html'), result.stdout);
  if (result.code !== 0 || !result.stdout.includes('data-test-status="passed"') || !result.stdout.includes('id="result" style="padding:0 16px">8/8</pre>')) {
    throw new Error(`隔离查看器测试失败，见${output}/result.html。${result.stderr.slice(-1000)}`);
  }
  console.log(`Kronos viewer browser tests passed: 8/8. Screenshot: ${resolve(output, 'viewer.png')}`);
} finally {
  await server.close();
  // Delete only the unique browser profile made by this run, within the verified test directory.
  if (resolve(profile).startsWith(output + sep) && /^profile-/.test(profile.slice(output.length + 1))) await rm(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
}
