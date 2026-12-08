#!/usr/bin/env node
/**
 * Atomically updates `release-manifest.config.json` and `public/version` from a locally built
 * standalone APK (`app-v2-default-release.v<name>.<code>.apk` or
 * `app-default-release.v<name>.<code>.apk`), automatically computing SHA-256 + exact byte size,
 * normalizing the deployed Cloudflare filename to `app-default-release.v<name>.<code>.apk`,
 * and shifting the previous release into `retainedReleases` (up to 2 builds) so mid-download
 * users on the prior version can finish resuming cleanly.
 *
 * Usage:
 *   node scripts/update-release-manifest.mjs \
 *     --apk ../light-novel-library_Wenku8_Android/LightNovelLibrary/app-v2/default/release/app-v2-default-release.v2.2.3.113.apk \
 *     --github-url https://github.com/MewX/light-novel-library_Wenku8_Android/releases/download/v2.2.3/app-v2-default-release.v2.2.3.113.apk \
 *     --notes-sc "优化应用内更新体验" \
 *     --notes-tc "優化應用程式內更新體驗"
 *
 * `--version-code` and `--version-name` are automatically inferred when either the GitHub URL
 * or local APK matches `app-v2-default-release.v<name>.<code>.apk` or
 * `app-default-release.v<name>.<code>.apk`. Deployed `fileName` is always normalized to
 * `app-default-release.v<name>.<code>.apk` unless `--file-name` is explicitly provided.
 * `--notes-sc-file` / `--notes-tc-file` can also be used for multiline markdown notes.
 */

import { createHash } from 'node:crypto'
import { createReadStream, existsSync } from 'node:fs'
import { readFile, stat, writeFile } from 'node:fs/promises'
import path from 'node:path'
import { pipeline } from 'node:stream/promises'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const ROOT_DIR = path.resolve(__dirname, '..')
const CONFIG_PATH = path.join(ROOT_DIR, 'release-manifest.config.json')
const PUBLIC_VERSION_PATH = path.join(ROOT_DIR, 'public', 'version')

const CF_STATIC_ASSET_MAX_BYTES = 25 * 1024 * 1024
const MAX_RETAINED_PREVIOUS_RELEASES = 2
const SUPPORTED_RELEASE_APK_REGEX =
  /^app(?:-v2)?-default-release\.v([0-9]+(?:\.[0-9A-Za-z._-]+)*)\.([0-9]+)\.apk$/

const KNOWN_VALUE_FLAGS = new Set([
  '--apk',
  '--version-code',
  '--version-name',
  '--file-name',
  '--github-url',
  '--notes-sc',
  '--notes-tc',
  '--notes-sc-file',
  '--notes-tc-file',
  '--release-page-url',
])

function parseReleaseApkFilename(fileName) {
  if (!fileName) return null
  const match = SUPPORTED_RELEASE_APK_REGEX.exec(fileName)
  if (!match) return null
  return {
    versionName: match[1],
    versionCode: Number.parseInt(match[2], 10),
  }
}

function parseArgs(argv) {
  const args = {}
  for (let i = 0; i < argv.length; i++) {
    const token = argv[i]
    if (!token.startsWith('--')) continue
    const eqIdx = token.indexOf('=')
    if (eqIdx !== -1) {
      const key = token.slice(0, eqIdx)
      if (!KNOWN_VALUE_FLAGS.has(key)) {
        throw new Error(`Unknown argument: ${key}`)
      }
      args[key.slice(2)] = token.slice(eqIdx + 1)
      continue
    }
    if (!KNOWN_VALUE_FLAGS.has(token)) {
      throw new Error(`Unknown argument: ${token}`)
    }
    const val = argv[i + 1]
    if (val === undefined || KNOWN_VALUE_FLAGS.has(val)) {
      throw new Error(`Missing value for argument ${token}`)
    }
    args[token.slice(2)] = val
    i++
  }
  return args
}

async function resolveOptionalText(inlineValue, filePath) {
  if (filePath) {
    return (await readFile(path.resolve(process.cwd(), filePath), 'utf8')).trim()
  }
  return (inlineValue || '').trim()
}

async function sha256File(filePath) {
  const hash = createHash('sha256')
  await pipeline(createReadStream(filePath), hash)
  return hash.digest('hex').toLowerCase()
}

async function main() {
  const args = parseArgs(process.argv.slice(2))
  const apkPath = args.apk ? path.resolve(process.cwd(), args.apk) : ''
  const githubUrl = (args['github-url'] || '').trim()

  if (!apkPath || !existsSync(apkPath)) {
    throw new Error(`APK file not found: ${apkPath || '(missing --apk)'}`)
  }
  if (!githubUrl.startsWith('https://')) {
    throw new Error(`Invalid --github-url (must be https://): ${githubUrl}`)
  }

  const urlFileName = decodeURIComponent(path.posix.basename(new URL(githubUrl).pathname))
  const parsedFromSource =
    parseReleaseApkFilename(args['file-name']) ||
    parseReleaseApkFilename(urlFileName) ||
    parseReleaseApkFilename(path.basename(apkPath))
  const explicitVersionCode = args['version-code'] !== undefined ? Number.parseInt(args['version-code'], 10) : null
  const explicitVersionName = args['version-name'] !== undefined ? args['version-name'].trim() : null

  if (explicitVersionCode !== null && parsedFromSource && explicitVersionCode !== parsedFromSource.versionCode) {
    throw new Error(
      `--version-code (${explicitVersionCode}) disagrees with APK filename versionCode (${parsedFromSource.versionCode})`,
    )
  }
  if (explicitVersionName && parsedFromSource && explicitVersionName !== parsedFromSource.versionName) {
    throw new Error(
      `--version-name (${explicitVersionName}) disagrees with APK filename versionName (${parsedFromSource.versionName})`,
    )
  }

  const versionCode = explicitVersionCode ?? parsedFromSource?.versionCode ?? Number.NaN
  const versionName = explicitVersionName || parsedFromSource?.versionName || ''

  if (!Number.isInteger(versionCode) || versionCode <= 0) {
    throw new Error(`Invalid or missing --version-code: ${args['version-code'] ?? '(not inferable from filename)'}`)
  }
  if (!versionName) {
    throw new Error('Missing --version-name (e.g. 2.2.3) and could not infer from APK filename')
  }

  // Always normalize the deployed Cloudflare static asset filename to a single canonical name
  // (`app-default-release.v<versionName>.<versionCode>.apk`), regardless of whether the GitHub
  // Release asset was uploaded with the `app-v2-` prefix or without it.
  const canonicalFileName = `app-default-release.v${versionName}.${versionCode}.apk`
  const fileName = (args['file-name'] || canonicalFileName).trim()
  if (!fileName || !fileName.endsWith('.apk')) {
    throw new Error(`Invalid APK fileName: ${fileName}`)
  }

  const notesSc = await resolveOptionalText(args['notes-sc'], args['notes-sc-file'])
  const notesTc = await resolveOptionalText(args['notes-tc'], args['notes-tc-file'])

  const fileStat = await stat(apkPath)
  if (fileStat.size <= 0 || fileStat.size > CF_STATIC_ASSET_MAX_BYTES) {
    throw new Error(
      `APK size (${fileStat.size} bytes) exceeds Cloudflare Workers Static Assets 25 MiB limit (${CF_STATIC_ASSET_MAX_BYTES} bytes). Consider switching apkUrl to R2 (Option C).`,
    )
  }

  const sha256 = await sha256File(apkPath)

  let existing = {
    schema: 1,
    primaryOrigin: 'https://wenku8.mewx.org',
    mirrorOrigins: [],
    current: null,
    retainedReleases: [],
  }
  if (existsSync(CONFIG_PATH)) {
    existing = JSON.parse(await readFile(CONFIG_PATH, 'utf8'))
  }

  const nextRetained = []
  if (existing.current && existing.current.versionCode !== versionCode) {
    nextRetained.push({
      versionCode: existing.current.versionCode,
      fileName: existing.current.fileName,
      sourceGithubUrl: existing.current.sourceGithubUrl,
      sha256: existing.current.sha256,
      sizeBytes: existing.current.sizeBytes,
    })
  }
  if (Array.isArray(existing.retainedReleases)) {
    for (const prev of existing.retainedReleases) {
      if (
        prev.versionCode !== versionCode &&
        !nextRetained.some((r) => r.versionCode === prev.versionCode) &&
        nextRetained.length < MAX_RETAINED_PREVIOUS_RELEASES
      ) {
        nextRetained.push(prev)
      }
    }
  }

  const updatedConfig = {
    schema: 1,
    primaryOrigin: existing.primaryOrigin || 'https://wenku8.mewx.org',
    mirrorOrigins: Array.isArray(existing.mirrorOrigins) ? existing.mirrorOrigins : [],
    current: {
      versionCode,
      versionName,
      fileName,
      sourceGithubUrl: githubUrl,
      sha256,
      sizeBytes: fileStat.size,
      releaseNotesSc: notesSc,
      releaseNotesTc: notesTc,
      releasePageUrl: (args['release-page-url'] || existing.current?.releasePageUrl || 'https://wenku8.mewx.org/').trim(),
    },
    retainedReleases: nextRetained,
  }

  await writeFile(CONFIG_PATH, `${JSON.stringify(updatedConfig, null, 2)}\n`, 'utf8')
  await writeFile(PUBLIC_VERSION_PATH, `${versionCode}\n`, 'utf8')

  console.log(`Updated release-manifest.config.json & public/version -> v${versionName} (build ${versionCode})`)
  console.log(`  fileName : ${fileName}`)
  console.log(`  sizeBytes: ${fileStat.size}`)
  console.log(`  sha256   : ${sha256}`)
  console.log(`  retained : ${nextRetained.map((r) => r.versionCode).join(', ') || 'none'}`)
}

main().catch((err) => {
  console.error(err instanceof Error ? err.message : String(err))
  process.exit(1)
})
