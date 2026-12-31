// Antigravity's official release manifest and archive format, also used by dsh-Go.
import { createHash } from 'node:crypto';
import { createWriteStream, existsSync } from 'node:fs';
import { chmod, copyFile, mkdir, mkdtemp, open, rename, rm } from 'node:fs/promises';
import { pipeline } from 'node:stream/promises';
import { Readable } from 'node:stream';
import { execFileSync } from 'node:child_process';
import { join } from 'node:path';

const manifests = 'https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests';
const architecture = { arm64: 'arm64', x64: 'amd64' }[process.arch];
if (!architecture) throw new Error('Unsupported architecture');
const musl = ['/lib/ld-musl-aarch64.so.1', '/lib/ld-musl-x86_64.so.1'].some(existsSync);
async function fetchRelease(url) {
  if (new URL(url).protocol !== 'https:') throw new Error('Expected an HTTPS release URL');
  const response = await fetch(url, { signal: AbortSignal.timeout(500_000) });
  if (!response.ok) throw new Error(`HTTP ${response.status}`);
  return response;
}
let manifest;
try {
  manifest = await (await fetchRelease(`${manifests}/linux_${architecture}${musl ? '_musl' : ''}.json`)).json();
} catch (error) {
  if (musl && error.message === 'HTTP 404') {
    console.error('ETA_AGY_DEBIAN_REQUIRED');
    process.exit(64);
  }
  throw error;
}
if (typeof manifest.url !== 'string' || !/^[0-9a-f]{128}$/i.test(manifest.sha512)) {
  throw new Error('Invalid Antigravity release manifest');
}
const staging = await mkdtemp('/tmp/eta-agy-');
const destination = '/usr/local/bin';
const pending = join(destination, `.eta-agy-${process.pid}`);
try {
  const response = await fetchRelease(manifest.url);
  const total = Number(response.headers.get('content-length')) || 0;
  const payload = join(staging, 'payload');
  const digest = createHash('sha512');
  let bytes = 0;
  let reported = 0;
  console.log(`ETA_DOWNLOAD 0 ${total}`);
  await pipeline(Readable.fromWeb(response.body), async function* (chunks) {
    for await (const chunk of chunks) {
      bytes += chunk.length;
      if (bytes > 512 * 1024 * 1024) throw new Error('Release archive exceeds 512 MB');
      digest.update(chunk);
      if (bytes - reported >= 1024 * 1024) {
        console.log(`ETA_DOWNLOAD ${bytes} ${total}`);
        reported = bytes;
      }
      yield chunk;
    }
  }, createWriteStream(payload));
  console.log(`ETA_DOWNLOAD ${bytes} ${total}`);
  if (digest.digest('hex') !== manifest.sha512.toLowerCase()) throw new Error('Release checksum mismatch');
  let binary = payload;
  if (new URL(manifest.url).pathname.endsWith('.tar.gz')) {
    binary = join(staging, 'antigravity');
    const handle = await open(binary, 'wx', 0o600);
    try {
      execFileSync('tar', ['-xOzf', payload, 'antigravity'], { stdio: ['ignore', handle.fd, 'inherit'] });
    } finally {
      await handle.close();
    }
  }
  await mkdir(destination, { recursive: true });
  await copyFile(binary, pending);
  await chmod(pending, 0o755);
  execFileSync(pending, ['--version'], { timeout: 15_000, stdio: 'inherit' });
  await rename(pending, join(destination, 'agy'));
  console.log(`Antigravity ${manifest.version ?? ''} installed`);
} finally {
  await rm(pending, { force: true });
  await rm(staging, { force: true, recursive: true });
}
