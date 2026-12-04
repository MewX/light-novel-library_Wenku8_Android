#!/usr/bin/env node
/**
 * Build-time APK staging script for Cloudflare Workers Static Assets (`wenku8.app` / `wenku8.mewx.org`).
 *
 * Guarantees:
 * 1. Zero Git bloat: APK binaries are fetched into git-ignored `dist/releases/` during build only.
 * 2. Atomic manifest + binary deploy: fails the build loudly (preventing partial CF deploys) if:
 *    - `public/version` disagrees with `release-manifest.config.json`'s `current.versionCode`,
 *    - any configured APK cannot be fetched (HTTP != 200),
 *    - any APK fails exact `sizeBytes` or `sha256` verification, or
 *    - any APK exceeds Cloudflare Workers Static Assets' 25 MiB per-file limit.
 * 3. Seamless mid-download rollover: stages both `current` and `retainedReleases` (previous 1-2
 *    versioned APKs) so in-flight HTTP Range resumes for the prior release complete cleanly.
 *
 * Set `SKIP_APK_FETCH=1` during offline frontend development to skip binary downloads while still
 * validating `release-manifest.config.json` and emitting `dist/update.json`.
 */

import { createHash } from 'node:crypto'
import { createReadStream, createWriteStream, existsSync } from 'node:fs'
import { copyFile, mkdir, readFile, stat, unlink, writeFile } from 'node:fs/promises'
import path from 'node:path'
import { Readable } from 'node:stream'
import { pipeline } from 'node:stream/promises'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const ROOT_DIR = path.resolve(__dirname, '..')
const DIST_DIR = path.join(ROOT_DIR, 'dist')
const RELEASES_DIST_DIR = path.join(DIST_DIR, 'releases')
const APK_CACHE_DIR = path.join(ROOT_DIR, '.apk-cache')
const CONFIG_PATH = path.join(ROOT_DIR, 'release-manifest.config.json')
const PUBLIC_VERSION_PATH = path.join(ROOT_DIR, 'public', 'version')

const CF_STATIC_ASSET_MAX_BYTES = 25 * 1024 * 1024 // 25 MiB hard per-file limit
const SHA256_REGEX = /^[0-9a-f]{64}$/i
const SAFE_FILENAME_REGEX = /^[a-zA-Z0-9._-]+\.apk$/

async function sha256File(filePath) {
  const hash = createHash('sha256')
  await pipeline(createReadStream(filePath), hash)
  return hash.digest('hex').toLowerCase()
}

async function verifyArtifact(filePath, expectedSizeBytes, expectedSha256) {
  if (!existsSync(filePath)) return { ok: false, reason: 'missing' }
  const info = await stat(filePath)
  if (info.size > CF_STATIC_ASSET_MAX_BYTES) {
    return { ok: false, reason: `exceeds_25mib_limit (${info.size} bytes)` }
  }
  if (info.size !== expectedSizeBytes) {
    return { ok: false, reason: `size_mismatch (expected ${expectedSizeBytes}, got ${info.size})` }
  }
  const actualSha = await sha256File(filePath)
  if (actualSha !== expectedSha256.toLowerCase()) {
    return { ok: false, reason: `sha256_mismatch (expected ${expectedSha256}, got ${actualSha})` }
  }
  return { ok: true }
}

function validateReleaseEntry(entry, label) {
  if (!entry || typeof entry !== 'object') {
    throw new Error(`[update-assets] Missing ${label} entry in release-manifest.config.json`)
  }
  if (!Number.isInteger(entry.versionCode) || entry.versionCode <= 0) {
    throw new Error(`[update-assets] Invalid ${label}.versionCode: ${entry.versionCode}`)
  }
  if (typeof entry.fileName !== 'string' || !SAFE_FILENAME_REGEX.test(entry.fileName)) {
    throw new Error(`[update-assets] Invalid ${label}.fileName: ${entry.fileName}`)
  }
  if (typeof entry.sourceGithubUrl !== 'string' || !entry.sourceGithubUrl.startsWith('https://')) {
    throw new Error(`[update-assets] Invalid ${label}.sourceGithubUrl: ${entry.sourceGithubUrl}`)
  }
  if (!Number.isInteger(entry.sizeBytes) || entry.sizeBytes <= 0 || entry.sizeBytes > CF_STATIC_ASSET_MAX_BYTES) {
    throw new Error(
      `[update-assets] Invalid ${label}.sizeBytes (${entry.sizeBytes}); must be 1..${CF_STATIC_ASSET_MAX_BYTES}`,
    )
  }
  if (typeof entry.sha256 !== 'string' || !SHA256_REGEX.test(entry.sha256)) {
    throw new Error(`[update-assets] Invalid ${label}.sha256: ${entry.sha256}`)
  }
}

async function stageArtifact(entry) {
  await mkdir(APK_CACHE_DIR, { recursive: true })
  await mkdir(RELEASES_DIST_DIR, { recursive: true })

  const cachedPath = path.join(APK_CACHE_DIR, entry.fileName)
  const distPath = path.join(RELEASES_DIST_DIR, entry.fileName)

  const cachedCheck = await verifyArtifact(cachedPath, entry.sizeBytes, entry.sha256)
  if (cachedCheck.ok) {
    await copyFile(cachedPath, distPath)
    console.log(`[update-assets] Reused verified cached APK: ${entry.fileName} (${entry.sizeBytes} bytes)`)
    return
  }

  console.log(`[update-assets] Fetching ${entry.fileName} from ${entry.sourceGithubUrl} ...`)
  const response = await fetch(entry.sourceGithubUrl, {
    redirect: 'follow',
    headers: {
      'User-Agent': 'wenku8-pages-release-builder/1.0',
    },
  })
  if (!response.ok || !response.body) {
    throw new Error(
      `[update-assets] Failed to download ${entry.sourceGithubUrl}: HTTP ${response.status} ${response.statusText}`,
    )
  }

  const tempPath = `${cachedPath}.tmp`
  try {
    await pipeline(Readable.fromWeb(response.body), createWriteStream(tempPath))
    const verified = await verifyArtifact(tempPath, entry.sizeBytes, entry.sha256)
    if (!verified.ok) {
      throw new Error(`[update-assets] Verification failed for ${entry.fileName}: ${verified.reason}`)
    }
    await copyFile(tempPath, cachedPath)
    await copyFile(tempPath, distPath)
    console.log(`[update-assets] Verified & staged ${entry.fileName} (sha256=${entry.sha256.slice(0, 12)}...)`)
  } finally {
    if (existsSync(tempPath)) {
      await unlink(tempPath).catch(() => {})
    }
  }
}

async function main() {
  if (!existsSync(CONFIG_PATH)) {
    console.log('[update-assets] No release-manifest.config.json found; skipping APK staging.')
    return
  }

  const config = JSON.parse(await readFile(CONFIG_PATH, 'utf8'))
  if (config.schema !== 1) {
    throw new Error(`[update-assets] Unsupported release-manifest.config.json schema: ${config.schema}`)
  }

  const current = config.current
  validateReleaseEntry(current, 'current')

  // Enforce strict parity between legacy `public/version` and structured `update.json`!
  const publicVersionRaw = (await readFile(PUBLIC_VERSION_PATH, 'utf8')).trim()
  const publicVersionCode = Number.parseInt(publicVersionRaw, 10)
  if (!Number.isInteger(publicVersionCode) || publicVersionCode !== current.versionCode) {
    throw new Error(
      `[update-assets] Desync detected: public/version (${publicVersionRaw}) != release-manifest.config.json current.versionCode (${current.versionCode}). Run scripts/update-release-manifest.mjs to update both atomically.`,
    )
  }

  const retained = Array.isArray(config.retainedReleases) ? config.retainedReleases : []
  retained.forEach((entry, idx) => validateReleaseEntry(entry, `retainedReleases[${idx}]`))

  const primaryOrigin = (config.primaryOrigin || 'https://wenku8.app').replace(/\/+$/, '')
  const mirrorOrigins = Array.isArray(config.mirrorOrigins)
    ? config.mirrorOrigins.map((o) => String(o).replace(/\/+$/, '')).filter(Boolean)
    : ['https://wenku8.mewx.org']

  const skipFetch = process.env.SKIP_APK_FETCH === '1' || process.env.SKIP_APK_FETCH === 'true'
  if (skipFetch) {
    console.log('[update-assets] SKIP_APK_FETCH=1 set; skipping binary downloads (manifest still validated).')
  } else {
    const seen = new Set()
    for (const entry of [current, ...retained]) {
      if (seen.has(entry.fileName)) continue
      seen.add(entry.fileName)
      await stageArtifact(entry)
    }
  }

  // Emit clean, minimal client-facing `dist/update.json` ONLY after all APK binaries succeeded!
  const clientManifest = {
    schema: 1,
    versionCode: current.versionCode,
    versionName: current.versionName || '',
    apkUrl: `${primaryOrigin}/releases/${current.fileName}`,
    apkMirrorUrls: mirrorOrigins.map((origin) => `${origin}/releases/${current.fileName}`),
    sha256: current.sha256.toLowerCase(),
    sizeBytes: current.sizeBytes,
    releaseNotesSc: current.releaseNotesSc || '',
    releaseNotesTc: current.releaseNotesTc || '',
    releasePageUrl: current.releasePageUrl || `${primaryOrigin}/`,
  }

  await mkdir(DIST_DIR, { recursive: true })
  await writeFile(path.join(DIST_DIR, 'update.json'), `${JSON.stringify(clientManifest, null, 2)}\n`, 'utf8')
  console.log(
    `[update-assets] Emitted dist/update.json (v${clientManifest.versionName} build ${clientManifest.versionCode})`,
  )
}

main().catch((err) => {
  console.error(err instanceof Error ? err.message : String(err))
  process.exit(1)
})
