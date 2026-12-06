#!/usr/bin/env node
/**
 * Automates `gh-pages` release manifest PR preparation when a GitHub Release is published.
 *
 * Capabilities:
 * - Accepts BOTH standalone APK naming conventions:
 *     1. `app-v2-default-release.v<versionName>.<versionCode>.apk` (Gradle `:app-v2` default output)
 *     2. `app-default-release.v<versionName>.<versionCode>.apk`    (classic release upload name)
 * - Explicitly ignores `playstore` / `debug` / `.aab` artifacts, draft releases, and prereleases.
 * - Anti-rollback protection: ignores edits to historical releases whose `versionCode` is lower
 *   than `gh-pages`'s current `release-manifest.config.json` (unless `ALLOW_ROLLBACK=true`).
 * - Downloads the APK via its public anonymous HTTPS `browser_download_url` (proving Cloudflare
 *   Workers Builds will be able to fetch it without credentials) and enforces the 25 MiB limit.
 * - Verifies APK signature (`apksigner verify`), `packageName == org.mewx.wenku8`, and exact
 *   binary `versionCode` / `versionName` parity (`aapt2 dump badging`).
 * - Extracts localized `releaseNotesSc` / `releaseNotesTc` from the GitHub Release body and strips
 *   Markdown syntax into clean plain text for the Android in-app update dialog.
 * - Invokes `gh-pages`'s `scripts/update-release-manifest.mjs` atomically so `public/version`,
 *   `release-manifest.config.json`, and `retainedReleases` stay in strict sync.
 *
 * Self-test:
 *   node .github/scripts/sync_gh_pages_release.mjs --self-test
 */

import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { createReadStream, createWriteStream, existsSync, readdirSync } from 'node:fs'
import { appendFile, mkdtemp, readFile, rm, stat, writeFile } from 'node:fs/promises'
import os from 'node:os'
import path from 'node:path'
import { Readable } from 'node:stream'
import { pipeline } from 'node:stream/promises'
import { fileURLToPath } from 'node:url'

const EXPECTED_PACKAGE_NAME = 'org.mewx.wenku8'
const CF_STATIC_ASSET_MAX_BYTES = 25 * 1024 * 1024 // 25 MiB hard per-file limit
const RELEASE_APK_REGEX =
  /^app(?:-v2)?-default-release\.v([0-9]+(?:\.[0-9A-Za-z._-]+)*)\.([0-9]+)\.apk$/

export function canonicalDeployedApkFileName(versionName, versionCode) {
  return `app-default-release.v${versionName}.${versionCode}.apk`
}

export function parseReleaseApkAssetName(name) {
  if (typeof name !== 'string') return null
  const match = RELEASE_APK_REGEX.exec(name.trim())
  if (!match) return null
  const versionName = match[1]
  const versionCode = Number.parseInt(match[2], 10)
  return {
    githubAssetName: name.trim(),
    fileName: canonicalDeployedApkFileName(versionName, versionCode),
    versionName,
    versionCode,
    isV2Prefixed: name.trim().startsWith('app-v2-default-release.'),
  }
}

export function selectReleaseApkAsset(assets) {
  const candidates = []
  for (const asset of Array.isArray(assets) ? assets : []) {
    if (!asset || typeof asset.name !== 'string') continue
    const parsed = parseReleaseApkAssetName(asset.name)
    if (!parsed) continue
    candidates.push({ asset, parsed })
  }
  if (candidates.length === 0) return null

  const distinctCodes = new Set(candidates.map((c) => c.parsed.versionCode))
  if (distinctCodes.size > 1) {
    throw new Error(
      `Multiple standalone APKs with conflicting versionCodes attached to this release: ${candidates
        .map((c) => `${c.parsed.githubAssetName} (${c.parsed.versionCode})`)
        .join(', ')}`,
    )
  }

  // Deterministic preference if both `app-v2-default-release...` and `app-default-release...`
  // are attached for the same build: prefer the native `:app-v2` Gradle filename.
  candidates.sort((a, b) => {
    if (a.parsed.isV2Prefixed !== b.parsed.isV2Prefixed) {
      return a.parsed.isV2Prefixed ? -1 : 1
    }
    return a.parsed.githubAssetName.localeCompare(b.parsed.githubAssetName)
  })
  return candidates[0]
}

function stripInlineMarkdown(line) {
  if (!line) return ''

  let sentinel = '\uE000'
  while (line.includes(sentinel)) {
    sentinel += '\uE001'
  }
  const tokens = []
  const stash = (literal) => {
    const id = tokens.length
    tokens.push(literal)
    return `${sentinel}T${id}${sentinel}`
  }

  let text = line.replace(/<br\s*\/?>/gi, '\n')

  // 1. Protect inline code spans (`code` or ``code with ` tick``), stripping enclosing backticks.
  text = text.replace(/(?<!`)(`+)(?!`)([\s\S]+?)(?<!`)\1(?!`)/g, (_, _ticks, inner) => {
    const cleaned =
      inner.length >= 2 && inner.startsWith(' ') && inner.endsWith(' ') && inner.trim().length > 0
        ? inner.slice(1, -1)
        : inner
    return stash(cleaned)
  })

  // 2. Protect backslash-escaped Markdown punctuation so `\*literal\*` stays `*literal*`.
  text = text.replace(/\\([\\`*_{}[\]()#+\-.!~|<>])/g, (_, ch) => stash(ch))

  // 3. Images: `![alt](url "title")` / `![alt][ref]` -> `alt`.
  text = text.replace(/!\[([^\]]*)\]\((?:[^()\s]+|\([^()\s]*\))+(?:\s+["'][^"']*["'])?\)/g, '$1')
  text = text.replace(/!\[([^\]]*)\]\[[^\]]*\]/g, '$1')

  // 4. Links & autolinks: `[label](url)` -> `label`, `<https://...>` -> `https://...`.
  text = text.replace(/\[([^\]]*)\]\((?:[^()\s]+|\([^()\s]*\))+(?:\s+["'][^"']*["'])?\)/g, '$1')
  text = text.replace(/\[([^\]]+)\]\[[^\]]*\]/g, '$1')
  text = text.replace(/<(https?:\/\/[^\s>]+)>/gi, '$1')
  text = text.replace(/<([A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,})>/g, '$1')

  // 5. Known inline HTML tags (keep inner text; preserve non-HTML angle brackets like `<versionName>`).
  text = text.replace(/<img\b[^>]*alt=["']([^"']*)["'][^>]*\/?>/gi, '$1')
  text = text.replace(/<(?:img|hr)\b[^>]*\/?>/gi, '')
  text = text.replace(/<\/?(?:details|ul|ol|blockquote)\b[^>]*>/gi, '')
  text = text.replace(/<\/(?:summary|p|div|h[1-6]|li)>\s*(?=\S)/gi, '\n')
  text = text.replace(
    /<\/?(?:a|b|strong|i|em|u|s|del|ins|code|pre|p|div|span|summary|sub|sup|kbd|mark|h[1-6]|li)\b[^>]*>/gi,
    '',
  )

  // 6. Emphasis & strikethrough (iterated for nested spans like `**bold *italic***`, while
  //    protecting snake_case identifiers and numeric expressions like `1920*1080`).
  for (let pass = 0; pass < 3; pass++) {
    const prev = text
    text = text
      .replace(/~~(?!\s)([^~\n]+?)(?<!\s)~~/g, '$1')
      .replace(/\*\*\*(?!\s)([^*\n]+?)(?<!\s)\*\*\*/g, '$1')
      .replace(/(?<![A-Za-z0-9_])___(?!\s)([^_\n]+?)(?<!\s)___(?![A-Za-z0-9_])/g, '$1')
      .replace(/\*\*(?!\s)((?:[^*\n]|\*(?!\*))+?)(?<!\s)\*\*/g, '$1')
      .replace(/(?<![A-Za-z0-9_])__(?!\s)((?:[^_\n]|_(?!_))+?)(?<!\s)__(?![A-Za-z0-9_])/g, '$1')
      .replace(/(?<![A-Za-z0-9*])\*(?!\s)([^*\n]+?)(?<!\s)\*(?![A-Za-z0-9*])/g, '$1')
      .replace(/(?<![A-Za-z0-9_])_(?!\s)([^_\n]+?)(?<!\s)_(?![A-Za-z0-9_])/g, '$1')
    if (text === prev) break
  }

  // 7. Common HTML entities.
  text = text
    .replace(/&nbsp;/gi, ' ')
    .replace(/&quot;/gi, '"')
    .replace(/&#39;|&apos;/gi, "'")
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/&amp;/gi, '&')

  // 8. Restore stashed code spans and escaped punctuation.
  if (tokens.length > 0) {
    const escapedSentinel = sentinel.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
    const tokenRegex = new RegExp(`${escapedSentinel}T(\\d+)${escapedSentinel}`, 'g')
    text = text.replace(tokenRegex, (_, idx) => tokens[Number(idx)])
  }

  return text
    .split('\n')
    .map((part) => part.replace(/[ \t]+$/g, ''))
    .join('\n')
}

export function stripMarkdownToPlainText(rawText) {
  if (typeof rawText !== 'string' || !rawText.trim()) {
    return ''
  }

  const lines = rawText
    .replace(/\r\n?/g, '\n')
    .replace(/<!--[\s\S]*?-->/g, '')
    .split('\n')

  const outputLines = []
  let fence = null

  for (const rawLine of lines) {
    const fenceOpen = /^\s*(`{3,}|~{3,})/.exec(rawLine)
    if (!fence && fenceOpen) {
      fence = { char: fenceOpen[1][0], len: fenceOpen[1].length }
      continue
    }
    if (fence) {
      const fenceClose = /^\s*(`{3,}|~{3,})\s*$/.exec(rawLine)
      if (fenceClose && fenceClose[1][0] === fence.char && fenceClose[1].length >= fence.len) {
        fence = null
        continue
      }
      outputLines.push(rawLine.replace(/[ \t]+$/g, ''))
      continue
    }

    // Reference link definitions (`[id]: https://...`) have no visible text.
    if (/^\s*\[[^\]]+\]:\s*\S+(?:\s+["'(].*["')])?\s*$/.test(rawLine)) {
      continue
    }

    // Horizontal rules / Setext heading underlines.
    if (/^\s*(?:[-*_]\s*){3,}$/.test(rawLine) || /^\s*={3,}\s*$/.test(rawLine)) {
      outputLines.push('')
      continue
    }

    // Markdown table alignment rows (`| :--- | :---: |`).
    if (/^\s*\|?(?:\s*:?-{3,}:?\s*\|)+\s*:?-{3,}:?\s*\|?\s*$/.test(rawLine)) {
      continue
    }

    // Strip blockquote prefixes (`> `, `>> `) and optional GitHub alert tags (`[!NOTE]`).
    let line = rawLine.replace(/^(?:\s*>\s?)+/, '')
    if (/^\[!(?:NOTE|TIP|IMPORTANT|WARNING|CAUTION)\]\s*$/i.test(line)) {
      continue
    }
    line = line.replace(/^\[!(?:NOTE|TIP|IMPORTANT|WARNING|CAUTION)\]\s+/i, '')

    // Markdown table data rows (`| col1 | col2 |`).
    if (/^\s*\|.+\|\s*$/.test(line)) {
      const cells = line
        .trim()
        .slice(1, -1)
        .split(/(?<!\\)\|/)
        .map((cell) => stripInlineMarkdown(cell.trim()).trim())
        .filter(Boolean)
      if (cells.length > 0) {
        outputLines.push(cells.join(' · '))
      }
      continue
    }

    // ATX headings (`# Title`, `### Section ###`).
    const headingMatch = /^\s*#{1,6}\s+(.+?)(?:\s+#+\s*)?$/.exec(line)
    if (headingMatch) {
      outputLines.push(stripInlineMarkdown(headingMatch[1]).trim())
      continue
    }

    // Task list items (`- [x] Done`, `* [ ] Todo`).
    const taskListMatch = /^(\s*)[-*+]\s+\[[ xX]\]\s+(.*)$/.exec(line)
    if (taskListMatch) {
      outputLines.push(`${taskListMatch[1]}- ${stripInlineMarkdown(taskListMatch[2])}`)
      continue
    }

    // Unordered list items (`- item`, `* item`, `+ item`).
    const unorderedListMatch = /^(\s*)[-*+]\s+(.*)$/.exec(line)
    if (unorderedListMatch) {
      outputLines.push(`${unorderedListMatch[1]}- ${stripInlineMarkdown(unorderedListMatch[2])}`)
      continue
    }

    // Ordered list items (`1. item`, `2) item`).
    const orderedListMatch = /^(\s*)(\d+)[.)]\s+(.*)$/.exec(line)
    if (orderedListMatch) {
      outputLines.push(`${orderedListMatch[1]}${orderedListMatch[2]}. ${stripInlineMarkdown(orderedListMatch[3])}`)
      continue
    }

    outputLines.push(stripInlineMarkdown(line))
  }

  return outputLines
    .join('\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim()
}

function classifyNotesHeading(headingText) {
  const normalized = stripInlineMarkdown(headingText)
    .toLowerCase()
    .replace(/[\s()（）[\]【】:：_*`-]+/g, '')
  if (
    normalized.includes('简体') ||
    normalized.includes('简中') ||
    normalized === 'sc' ||
    normalized === 'zhcn' ||
    normalized === 'zhhans'
  ) {
    return 'sc'
  }
  if (
    normalized.includes('繁體') ||
    normalized.includes('繁体') ||
    normalized.includes('繁中') ||
    normalized === 'tc' ||
    normalized === 'zhtw' ||
    normalized === 'zhhk' ||
    normalized === 'zhhant'
  ) {
    return 'tc'
  }
  return null
}

function stripGithubFullChangelogFooter(text) {
  return text
    .replace(
      /(?:^|\n{1,3})(?:\*\*Full Changelog\*\*|Full Changelog):\s*(?:https:\/\/github\.com\/\S+|\[[^\]]+\]\(https:\/\/github\.com\/[^)]+\))\s*$/i,
      '',
    )
    .trim()
}

export function extractReleaseNotes(rawBody) {
  if (typeof rawBody !== 'string' || !rawBody.trim()) {
    return { notesSc: '', notesTc: '' }
  }
  const normalized = stripGithubFullChangelogFooter(rawBody.replace(/\r\n?/g, '\n').trim())
  if (!normalized) {
    return { notesSc: '', notesTc: '' }
  }

  const lines = normalized.split('\n')
  const sections = { sc: [], tc: [] }
  let active = null
  let activeLevel = 0
  let foundExplicitSection = false
  let fence = null

  for (const line of lines) {
    const fenceOpen = /^\s*(`{3,}|~{3,})/.exec(line)
    if (!fence && fenceOpen) {
      fence = { char: fenceOpen[1][0], len: fenceOpen[1].length }
      if (active) sections[active].push(line)
      continue
    }
    if (fence) {
      const fenceClose = /^\s*(`{3,}|~{3,})\s*$/.exec(line)
      if (fenceClose && fenceClose[1][0] === fence.char && fenceClose[1].length >= fence.len) {
        fence = null
      }
      if (active) sections[active].push(line)
      continue
    }

    const headingMatch = /^(#{1,6})\s+(.+?)(?:\s+#+\s*)?$/.exec(line)
    if (headingMatch) {
      const level = headingMatch[1].length
      const bucket = level <= 4 ? classifyNotesHeading(headingMatch[2]) : null
      if (bucket) {
        active = bucket
        activeLevel = level
        foundExplicitSection = true
        continue
      }
      if (active && level > activeLevel) {
        // Keep nested subheadings inside an explicit SC/TC section (e.g. `### 新功能` under `## 简体中文`).
        sections[active].push(line)
        continue
      }
      // Any sibling or higher-level non-locale heading terminates an explicit SC/TC section cleanly.
      active = null
      activeLevel = 0
      continue
    }
    if (active) {
      sections[active].push(line)
    }
  }

  if (foundExplicitSection) {
    return {
      notesSc: stripMarkdownToPlainText(stripGithubFullChangelogFooter(sections.sc.join('\n').trim())),
      notesTc: stripMarkdownToPlainText(stripGithubFullChangelogFooter(sections.tc.join('\n').trim())),
    }
  }

  // Standard single-body release notes (like MewX's v2.2.2 / v2.3.0 releases): populate
  // `releaseNotesSc` as clean plain text and leave `releaseNotesTc` empty so Android TC locale
  // cleanly falls back to `releaseNotesSc` unless customized in the PR before merge.
  return {
    notesSc: stripMarkdownToPlainText(normalized),
    notesTc: '',
  }
}

export function parseAapt2Badging(output) {
  const pkgMatch = /package:\s+name='([^']+)'\s+versionCode='(\d+)'\s+versionName='([^']*)'/.exec(output)
  if (!pkgMatch) {
    throw new Error('Failed to parse package/versionCode/versionName from `aapt2 dump badging` output')
  }
  const hasInstallPackagesPerm = /uses-permission:\s+name='android\.permission\.REQUEST_INSTALL_PACKAGES'/.test(output)
  return {
    packageName: pkgMatch[1],
    versionCode: Number.parseInt(pkgMatch[2], 10),
    versionName: pkgMatch[3],
    hasInstallPackagesPerm,
  }
}

export function parseApksignerCerts(output) {
  // Matches both build-tools <=36 (`Signer #1 certificate ...`) and
  // build-tools 37+ (`V2 Signer: certificate ...`, `V3 Signer: certificate ...`).
  const dnMatch = /(?:Signer #1|V\d+(?:\.\d+)? Signer):?\s+certificate DN:\s*(.+)/.exec(output)
  const sha256Match = /(?:Signer #1|V\d+(?:\.\d+)? Signer):?\s+certificate SHA-256 digest:\s*([0-9a-fA-F]{64})/.exec(
    output,
  )
  return {
    signerDn: dnMatch ? dnMatch[1].trim() : '',
    signerSha256: sha256Match ? sha256Match[1].toLowerCase() : '',
  }
}

export function buildPrBranchName(versionName, versionCode) {
  const safeVersion = String(versionName)
    .trim()
    .replace(/[^0-9A-Za-z._-]+/g, '-')
    .replace(/^-+|-+$/g, '')
  return `release/gh-pages-v${safeVersion}-${versionCode}`
}

export function checkVersionProgression(releaseVersionCode, currentVersionCode, allowRollback) {
  if (Number.isInteger(currentVersionCode) && releaseVersionCode < currentVersionCode && !allowRollback) {
    return {
      allowed: false,
      reason: `Release versionCode (${releaseVersionCode}) is older than current gh-pages versionCode (${currentVersionCode})`,
    }
  }
  return { allowed: true, reason: '' }
}

function compareSemverDesc(a, b) {
  const pa = a.split(/[^0-9]+/).filter(Boolean).map((n) => Number.parseInt(n, 10))
  const pb = b.split(/[^0-9]+/).filter(Boolean).map((n) => Number.parseInt(n, 10))
  const len = Math.max(pa.length, pb.length)
  for (let i = 0; i < len; i++) {
    const diff = (pb[i] || 0) - (pa[i] || 0)
    if (diff !== 0) return diff
  }
  return b.localeCompare(a)
}

function findAndroidBuildToolsDir() {
  const sdkCandidates = [
    process.env.ANDROID_HOME,
    process.env.ANDROID_SDK_ROOT,
    process.platform === 'win32' && process.env.LOCALAPPDATA
      ? path.join(process.env.LOCALAPPDATA, 'Android', 'Sdk')
      : null,
  ].filter(Boolean)

  for (const sdkRoot of sdkCandidates) {
    const buildToolsRoot = path.join(sdkRoot, 'build-tools')
    if (!existsSync(buildToolsRoot)) continue
    const versions = readdirSync(buildToolsRoot, { withFileTypes: true })
      .filter((d) => d.isDirectory())
      .map((d) => d.name)
      .sort(compareSemverDesc)
    for (const ver of versions) {
      const dir = path.join(buildToolsRoot, ver)
      const aapt2 = path.join(dir, process.platform === 'win32' ? 'aapt2.exe' : 'aapt2')
      const apksigner = path.join(dir, process.platform === 'win32' ? 'apksigner.bat' : 'apksigner')
      const apksignerJar = path.join(dir, 'lib', 'apksigner.jar')
      if (existsSync(aapt2) && (existsSync(apksignerJar) || existsSync(apksigner))) {
        return { version: ver, aapt2, apksigner, apksignerJar: existsSync(apksignerJar) ? apksignerJar : null }
      }
    }
  }
  return null
}

function inspectApkWithAndroidSdk(apkPath, expectedVersionCode, expectedVersionName, allowMissingSdk) {
  const tools = findAndroidBuildToolsDir()
  if (!tools) {
    if (allowMissingSdk) {
      return {
        verifiedBySdk: false,
        buildToolsVersion: '',
        packageName: EXPECTED_PACKAGE_NAME,
        signerDn: '',
        signerSha256: '',
        hasInstallPackagesPerm: null,
      }
    }
    throw new Error(
      'Android build-tools (aapt2 + apksigner) not found under ANDROID_HOME/ANDROID_SDK_ROOT; cannot verify APK signature and manifest.',
    )
  }

  let signerOutput
  try {
    if (tools.apksignerJar) {
      const javaExe = process.env.JAVA_HOME
        ? path.join(process.env.JAVA_HOME, 'bin', process.platform === 'win32' ? 'java.exe' : 'java')
        : 'java'
      signerOutput = execFileSync(javaExe, ['-jar', tools.apksignerJar, 'verify', '--print-certs', apkPath], {
        encoding: 'utf8',
      })
    } else {
      signerOutput = execFileSync(tools.apksigner, ['verify', '--print-certs', apkPath], {
        encoding: 'utf8',
      })
    }
  } catch (err) {
    const stderr = err?.stderr ? String(err.stderr).trim() : String(err)
    throw new Error(`APK signature verification failed (is this an unsigned build?): ${stderr}`)
  }
  const signerInfo = parseApksignerCerts(signerOutput)
  if (!signerInfo.signerSha256) {
    throw new Error(`apksigner succeeded but returned no certificate SHA-256 digest. Output:\n${signerOutput}`)
  }

  const badgingOutput = execFileSync(tools.aapt2, ['dump', 'badging', apkPath], {
    encoding: 'utf8',
  })
  const badging = parseAapt2Badging(badgingOutput)

  if (badging.packageName !== EXPECTED_PACKAGE_NAME) {
    throw new Error(`APK packageName mismatch: expected '${EXPECTED_PACKAGE_NAME}', got '${badging.packageName}'`)
  }
  if (badging.versionCode !== expectedVersionCode) {
    throw new Error(
      `APK AndroidManifest versionCode (${badging.versionCode}) disagrees with filename versionCode (${expectedVersionCode})`,
    )
  }
  if (badging.versionName !== expectedVersionName) {
    throw new Error(
      `APK AndroidManifest versionName ('${badging.versionName}') disagrees with filename versionName ('${expectedVersionName}')`,
    )
  }

  return {
    verifiedBySdk: true,
    buildToolsVersion: tools.version,
    packageName: badging.packageName,
    signerDn: signerInfo.signerDn,
    signerSha256: signerInfo.signerSha256,
    hasInstallPackagesPerm: badging.hasInstallPackagesPerm,
  }
}

async function sha256File(filePath) {
  const hash = createHash('sha256')
  await pipeline(createReadStream(filePath), hash)
  return hash.digest('hex').toLowerCase()
}

async function fetchGithubJson(url, token) {
  const headers = {
    Accept: 'application/vnd.github+json',
    'User-Agent': 'wenku8-gh-pages-release-sync/1.0',
    'X-GitHub-Api-Version': '2022-11-28',
  }
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }
  const res = await fetch(url, { headers })
  if (!res.ok) {
    const body = await res.text().catch(() => '')
    throw new Error(`GitHub API GET ${url} failed: HTTP ${res.status} ${res.statusText} ${body.slice(0, 300)}`)
  }
  return res.json()
}

async function resolveTargetRelease({ repo, token, releaseTag, releaseId, eventPath }) {
  if (releaseTag) {
    if (releaseTag.toLowerCase() === 'latest') {
      return fetchGithubJson(`https://api.github.com/repos/${repo}/releases/latest`, token)
    }
    return fetchGithubJson(
      `https://api.github.com/repos/${repo}/releases/tags/${encodeURIComponent(releaseTag)}`,
      token,
    )
  }
  if (releaseId) {
    return fetchGithubJson(`https://api.github.com/repos/${repo}/releases/${releaseId}`, token)
  }
  if (eventPath && existsSync(eventPath)) {
    const payload = JSON.parse(await readFile(eventPath, 'utf8'))
    if (payload?.release?.id) {
      return fetchGithubJson(`https://api.github.com/repos/${repo}/releases/${payload.release.id}`, token)
    }
    if (payload?.release) {
      return payload.release
    }
  }
  return fetchGithubJson(`https://api.github.com/repos/${repo}/releases/latest`, token)
}

async function downloadPublicApk(url, destPath) {
  // Deliberately NO Authorization header: proves Cloudflare Workers Builds can download
  // the asset anonymously over public HTTPS.
  const res = await fetch(url, {
    redirect: 'follow',
    headers: {
      'User-Agent': 'wenku8-gh-pages-release-sync/1.0',
    },
  })
  if (!res.ok || !res.body) {
    throw new Error(
      `Anonymous HTTPS download of ${url} failed: HTTP ${res.status} ${res.statusText} (ensure the GitHub Release is published and not a draft)`,
    )
  }
  await pipeline(Readable.fromWeb(res.body), createWriteStream(destPath))
  const info = await stat(destPath)
  if (info.size <= 0 || info.size > CF_STATIC_ASSET_MAX_BYTES) {
    throw new Error(
      `Downloaded APK size (${info.size} bytes) exceeds Cloudflare Workers Static Assets 25 MiB limit (${CF_STATIC_ASSET_MAX_BYTES} bytes).`,
    )
  }
  return info.size
}

function buildPrBodyMarkdown(meta) {
  const sizeMiB = (meta.sizeBytes / (1024 * 1024)).toFixed(2)
  const retainedText =
    meta.retainedVersionCodes.length > 0 ? meta.retainedVersionCodes.map((c) => `\`${c}\``).join(', ') : '无'
  const installPermText =
    meta.hasInstallPackagesPerm === true
      ? '✅ 已声明 (`default` 直装渠道)'
      : meta.hasInstallPackagesPerm === false
        ? '⚠️ 未声明（若为 v2.2.3+ 请确认未误传 `playstore` 包）'
        : 'ℹ️ 未检查'

  return [
    `自动同步 GitHub Release [\`${meta.releaseTag}\`](${meta.releaseUrl}) 到 \`gh-pages\` 更新清单（\`release-manifest.config.json\` + \`public/version\`）。`,
    '',
    `> 合并本 PR 后，Cloudflare Workers Builds 将自动运行 \`npm run build\`，拉取校验 APK 并**原子切换** \`https://wenku8.app/update.json\`、\`/version\` 与 \`/releases/${meta.fileName}\`（不提交任何 \`.apk\` 进 Git）。`,
    '',
    '### 发布校验摘要',
    '| 检查项 | 结果 |',
    '| :--- | :--- |',
    `| 版本 | \`v${meta.versionName}\` (build \`${meta.versionCode}\`) |`,
    `| GitHub Release 源包 | [\`${meta.githubAssetName}\`](${meta.githubUrl}) |`,
    `| 官网统一部署文件名 | \`https://wenku8.app/releases/${meta.fileName}\` |`,
    `| 文件大小 | \`${meta.sizeBytes}\` bytes (${sizeMiB} MiB ≤ 25 MiB 上限) |`,
    `| SHA-256 | \`${meta.sha256}\` |`,
    `| 签名校验 (\`apksigner\`) | ${meta.verifiedBySdk ? `✅ 通过 · \`${meta.signerDn || 'OK'}\`<br>Cert SHA-256: \`${meta.signerSha256}\`` : '⚠️ 跳过'} |`,
    `| 清单校验 (\`aapt2\`) | ${meta.verifiedBySdk ? `✅ \`${meta.packageName}\` · \`versionCode=${meta.versionCode}\` · \`versionName=${meta.versionName}\`` : '⚠️ 跳过'} |`,
    `| \`REQUEST_INSTALL_PACKAGES\` | ${installPermText} |`,
    `| 保留旧版本 (\`retainedReleases\`) | ${retainedText} |`,
    '',
    '### 合并前确认清单',
    '- [ ] 检查 `release-manifest.config.json` 中的 `releaseNotesSc` / `releaseNotesTc`（已自动剥离 Markdown 语法；如需补充繁体或精简文案，可直接在 PR 的 **Files changed** 中编辑提交）',
    '- [ ] （可选）如需同步推送客户端公告，请在本分支一并更新 `public/args/notice_sc` 与 `public/args/notice_tc`',
    '- [ ] 点击 **Merge pull request** 触发 Cloudflare Workers Builds 自动原子部署',
    '',
    '### 合并部署后核验命令',
    '```bash',
    'curl -sI https://wenku8.app/update.json',
    'curl -s  https://wenku8.app/update.json',
    'curl -s  https://wenku8.app/version',
    `curl -sI https://wenku8.app/releases/${meta.fileName}`,
    `curl -sI https://wenku8.mewx.org/releases/${meta.fileName}`,
    '```',
    '',
  ].join('\n')
}

function parseCliArgs(argv) {
  const args = {}
  for (let i = 0; i < argv.length; i++) {
    const token = argv[i]
    if (token === '--self-test' || token === '--dry-run' || token === '--skip-sdk-verify') {
      args[token.slice(2)] = true
      continue
    }
    if (token.startsWith('--')) {
      const val = argv[i + 1]
      if (val === undefined) throw new Error(`Missing value for ${token}`)
      args[token.slice(2)] = val
      i++
    }
  }
  return args
}

function runSelfTests() {
  // 1. Both supported standalone APK filename patterns match and normalize to the canonical deployed name;
  //    playstore & debug artifacts are rejected.
  const v2Match = parseReleaseApkAssetName('app-v2-default-release.v2.2.3.113.apk')
  assert.deepEqual(v2Match, {
    githubAssetName: 'app-v2-default-release.v2.2.3.113.apk',
    fileName: 'app-default-release.v2.2.3.113.apk',
    versionName: '2.2.3',
    versionCode: 113,
    isV2Prefixed: true,
  })
  const classicMatch = parseReleaseApkAssetName('app-default-release.v2.2.2.112.apk')
  assert.deepEqual(classicMatch, {
    githubAssetName: 'app-default-release.v2.2.2.112.apk',
    fileName: 'app-default-release.v2.2.2.112.apk',
    versionName: '2.2.2',
    versionCode: 112,
    isV2Prefixed: false,
  })
  const suffixMatch = parseReleaseApkAssetName('app-v2-default-release.v2.3.0-rc1.120.apk')
  assert.equal(suffixMatch.versionName, '2.3.0-rc1')
  assert.equal(suffixMatch.versionCode, 120)
  assert.equal(suffixMatch.fileName, 'app-default-release.v2.3.0-rc1.120.apk')

  assert.equal(parseReleaseApkAssetName('app-v2-playstore-release.v2.2.3.113.apk'), null)
  assert.equal(parseReleaseApkAssetName('app-v2-default-debug.v2.2.3.113.apk'), null)
  assert.equal(parseReleaseApkAssetName('app-v2-playstore-release.aab'), null)
  assert.equal(parseReleaseApkAssetName('SHA256SUMS.txt'), null)

  // 2. Asset selection priority & conflict rejection.
  const pickedSingleClassic = selectReleaseApkAsset([
    { name: 'app-v2-playstore-release.aab', browser_download_url: 'https://example.com/a.aab' },
    { name: 'app-default-release.v2.2.2.112.apk', browser_download_url: 'https://example.com/112.apk' },
  ])
  assert.equal(pickedSingleClassic.parsed.githubAssetName, 'app-default-release.v2.2.2.112.apk')
  assert.equal(pickedSingleClassic.parsed.fileName, 'app-default-release.v2.2.2.112.apk')

  const pickedBothSameBuild = selectReleaseApkAsset([
    { name: 'app-default-release.v2.2.3.113.apk', browser_download_url: 'https://example.com/classic.apk' },
    { name: 'app-v2-default-release.v2.2.3.113.apk', browser_download_url: 'https://example.com/v2.apk' },
  ])
  assert.equal(pickedBothSameBuild.parsed.githubAssetName, 'app-v2-default-release.v2.2.3.113.apk')
  assert.equal(pickedBothSameBuild.parsed.fileName, 'app-default-release.v2.2.3.113.apk')

  assert.throws(() => {
    selectReleaseApkAsset([
      { name: 'app-default-release.v2.2.2.112.apk', browser_download_url: 'https://example.com/112.apk' },
      { name: 'app-v2-default-release.v2.2.3.113.apk', browser_download_url: 'https://example.com/113.apk' },
    ])
  }, /conflicting versionCodes/i)

  // 3. Anti-rollback guard.
  assert.equal(checkVersionProgression(111, 112, false).allowed, false)
  assert.equal(checkVersionProgression(111, 112, true).allowed, true)
  assert.equal(checkVersionProgression(112, 112, false).allowed, true)
  assert.equal(checkVersionProgression(113, 112, false).allowed, true)

  // 4. Release notes extraction (plain + Markdown stripping + bilingual + nested headings + Full Changelog trimming).
  const plainNotes = extractReleaseNotes(
    '更新内容：\n- 修复闪退\n- 优化更新\n\n**Full Changelog**: https://github.com/MewX/light-novel-library_Wenku8_Android/compare/v2.2.1...v2.2.2\n',
  )
  assert.equal(plainNotes.notesSc, '更新内容：\n- 修复闪退\n- 优化更新')
  assert.equal(plainNotes.notesTc, '')

  const markdownV230Notes = extractReleaseNotes(
    [
      '## v2.2.0 -> v2.3.0 更新日志（直装版 / GitHub Release）',
      '',
      '### 新功能与体验升级',
      '- **阅读器外观工作室与全局主题解耦**（#254, #122）：支持**原地一键开启网络优化**（无需跳转设置页）。',
      '- **离线凭证与多设备支持**：单账号最多支持同时激活 **7 台设备**。',
      '',
      '### 网络、缓存与稳定性修复',
      '- **图片缓存防投毒与自愈**：拦截运营商劫持页（`HTTP 200 text/html`）或空响应进入缓存。',
      '',
      '**Full Changelog**: https://github.com/MewX/light-novel-library_Wenku8_Android/compare/v2.2.2...v2.3.0',
    ].join('\n'),
  )
  assert.equal(
    markdownV230Notes.notesSc,
    [
      'v2.2.0 -> v2.3.0 更新日志（直装版 / GitHub Release）',
      '',
      '新功能与体验升级',
      '- 阅读器外观工作室与全局主题解耦（#254, #122）：支持原地一键开启网络优化（无需跳转设置页）。',
      '- 离线凭证与多设备支持：单账号最多支持同时激活 7 台设备。',
      '',
      '网络、缓存与稳定性修复',
      '- 图片缓存防投毒与自愈：拦截运营商劫持页（HTTP 200 text/html）或空响应进入缓存。',
    ].join('\n'),
  )
  assert.equal(markdownV230Notes.notesTc, '')

  const bilingualNotes = extractReleaseNotes(
    '## 简体中文\n- 简体条目\n\n## 繁體中文\n- 繁體條目\n\n**Full Changelog**: https://github.com/MewX/repo/compare/a...b',
  )
  assert.equal(bilingualNotes.notesSc, '- 简体条目')
  assert.equal(bilingualNotes.notesTc, '- 繁體條目')

  const bilingualNestedMarkdown = extractReleaseNotes(
    [
      '# v2.3.1 更新日志',
      '',
      '## **简体中文**',
      '### 新功能',
      '* **阅读器**支持 [`自定义背景`](https://wenku8.app)',
      '```bash',
      '# code fence comment should not close SC section',
      'echo "**keep raw**"',
      '```',
      '',
      '## 繁體中文',
      '### 新功能',
      '+ **閱讀器**支援 `自訂背景`',
      '',
      '## Checksums',
      '- `deadbeef`',
    ].join('\n'),
  )
  assert.equal(
    bilingualNestedMarkdown.notesSc,
    [
      '新功能',
      '- 阅读器支持 自定义背景',
      '# code fence comment should not close SC section',
      'echo "**keep raw**"',
    ].join('\n'),
  )
  assert.equal(bilingualNestedMarkdown.notesTc, '新功能\n- 閱讀器支援 自訂背景')

  // 4b. Direct stripMarkdownToPlainText coverage (inline syntax, identifiers, escapes, tables, alerts, HTML).
  assert.equal(
    stripMarkdownToPlainText(
      [
        '<!-- hidden comment',
        'still hidden -->',
        '### **重点修复** ###',
        '> [!IMPORTANT]',
        '> - [x] 修复 **嵌套 *斜体* 与 ~~废弃~~** 文案',
        '> - [ ] 查看 [发布说明](https://wenku8.app/docs_(v2) "docs") 与 [参考文档][doc] 和 <https://wenku8.app>',
        '',
        '1. 保留标识符 `REQUEST_INSTALL_PACKAGES`、notice_sc、`a**b**c` 与 ``use `tick` inside``',
        '2) 保留表达式 1920*1080 与 2560*1440、2 * 3 + 4 * 5、支持 *.apk 与 *.aab、API <= 28、<versionName>',
        '3. 保留转义 \\*星号\\* 与 \\_下划线\\_，解析 __粗体__、_斜体_、***粗斜*** 与 ![封面图](https://example.com/a.png)',
        '',
        '---',
        '| 项目 | 说明 |',
        '| :--- | :--- |',
        '| **渠道** | `default` \\| 直装版 |',
        '',
        '<details><summary>更多信息</summary>第一行<br/>第二行 &amp; &lt;ok&gt;</details>',
        '',
        '[doc]: https://wenku8.app/docs',
      ].join('\n'),
    ),
    [
      '重点修复',
      '- 修复 嵌套 斜体 与 废弃 文案',
      '- 查看 发布说明 与 参考文档 和 https://wenku8.app',
      '',
      '1. 保留标识符 REQUEST_INSTALL_PACKAGES、notice_sc、a**b**c 与 use `tick` inside',
      '2. 保留表达式 1920*1080 与 2560*1440、2 * 3 + 4 * 5、支持 *.apk 与 *.aab、API <= 28、<versionName>',
      '3. 保留转义 *星号* 与 _下划线_，解析 粗体、斜体、粗斜 与 封面图',
      '',
      '项目 · 说明',
      '渠道 · default | 直装版',
      '',
      '更多信息',
      '第一行',
      '第二行 & <ok>',
    ].join('\n'),
  )

  assert.equal(stripMarkdownToPlainText(''), '')
  assert.deepEqual(extractReleaseNotes(''), { notesSc: '', notesTc: '' })

  // 5. aapt2 & apksigner output parsers.
  const badging = parseAapt2Badging(
    "package: name='org.mewx.wenku8' versionCode='113' versionName='2.2.3' compileSdkVersion='37'\n" +
      "uses-permission: name='android.permission.INTERNET'\n" +
      "uses-permission: name='android.permission.REQUEST_INSTALL_PACKAGES'\n",
  )
  assert.deepEqual(badging, {
    packageName: 'org.mewx.wenku8',
    versionCode: 113,
    versionName: '2.2.3',
    hasInstallPackagesPerm: true,
  })

  const certs36 = parseApksignerCerts(
    'Signer #1 certificate DN: CN=MewX, OU=MewX, O=MewX\n' +
      'Signer #1 certificate SHA-256 digest: 0dca915d0cf6a18e3d46b21e6b751e783941bb1de93852a8e835cbac6b9b00b5\n',
  )
  assert.equal(certs36.signerDn, 'CN=MewX, OU=MewX, O=MewX')
  assert.equal(certs36.signerSha256, '0dca915d0cf6a18e3d46b21e6b751e783941bb1de93852a8e835cbac6b9b00b5')

  const certs37 = parseApksignerCerts(
    'V2 Signer: certificate DN: CN=MewX, OU=MewX, O=MewX\n' +
      'V2 Signer: certificate SHA-256 digest: 0dca915d0cf6a18e3d46b21e6b751e783941bb1de93852a8e835cbac6b9b00b5\n',
  )
  assert.equal(certs37.signerDn, 'CN=MewX, OU=MewX, O=MewX')
  assert.equal(certs37.signerSha256, '0dca915d0cf6a18e3d46b21e6b751e783941bb1de93852a8e835cbac6b9b00b5')

  // 6. Branch naming.
  assert.equal(buildPrBranchName('2.2.3', 113), 'release/gh-pages-v2.2.3-113')
  assert.equal(buildPrBranchName('2.3.0-rc1', 120), 'release/gh-pages-v2.3.0-rc1-120')

  console.log('[sync-gh-pages] All offline self-tests passed.')
}

async function writeResult(outputJsonPath, githubOutputPath, result) {
  if (outputJsonPath) {
    await writeFile(outputJsonPath, `${JSON.stringify(result, null, 2)}\n`, 'utf8')
  }
  if (githubOutputPath) {
    const clean = (v) => String(v ?? '').replace(/[\r\n]+/g, ' ').trim()
    const lines = [
      `status=${clean(result.status)}`,
      `reason=${clean(result.reason)}`,
      `branch_name=${clean(result.branchName)}`,
      `pr_title=${clean(result.prTitle)}`,
      `version_code=${clean(result.versionCode)}`,
      `version_name=${clean(result.versionName)}`,
      `file_name=${clean(result.fileName)}`,
    ]
    await appendFile(githubOutputPath, `${lines.join('\n')}\n`, 'utf8')
  }
}

async function main() {
  const args = parseCliArgs(process.argv.slice(2))
  if (args['self-test']) {
    runSelfTests()
    return
  }

  const ghPagesDir = path.resolve(process.cwd(), args['gh-pages-dir'] || 'gh-pages-repo')
  const outputJsonPath = args['output-json'] ? path.resolve(process.cwd(), args['output-json']) : null
  const githubOutputPath = args['github-output'] ? path.resolve(process.cwd(), args['github-output']) : null
  const prBodyPath = args['pr-body-file'] ? path.resolve(process.cwd(), args['pr-body-file']) : null
  const dryRun = Boolean(args['dry-run'])
  const skipSdkVerify = Boolean(args['skip-sdk-verify'])

  const repo = process.env.GITHUB_REPOSITORY || 'MewX/light-novel-library_Wenku8_Android'
  const token = process.env.GH_TOKEN || process.env.GITHUB_TOKEN || ''
  const eventName = process.env.GITHUB_EVENT_NAME || 'workflow_dispatch'
  const releaseTag = (process.env.INPUT_RELEASE_TAG || '').trim()
  const releaseId = (process.env.RELEASE_ID || '').trim()
  const allowPrerelease = process.env.INPUT_ALLOW_PRERELEASE === 'true'
  const allowRollback = process.env.INPUT_ALLOW_ROLLBACK === 'true'
  const notesScOverride = (process.env.INPUT_NOTES_SC || '').trim()
  const notesTcOverride = (process.env.INPUT_NOTES_TC || '').trim()

  const updateScriptPath = path.join(ghPagesDir, 'scripts', 'update-release-manifest.mjs')
  if (!existsSync(updateScriptPath)) {
    throw new Error(
      `Missing ${updateScriptPath}. Ensure the gh-pages branch contains scripts/update-release-manifest.mjs first.`,
    )
  }

  const release = await resolveTargetRelease({
    repo,
    token,
    releaseTag,
    releaseId,
    eventPath: process.env.GITHUB_EVENT_PATH,
  })

  console.log(`[sync-gh-pages] Inspecting release ${release.tag_name} (draft=${release.draft}, prerelease=${release.prerelease})`)

  if (release.draft) {
    const result = { status: 'skipped', reason: 'Draft release ignored', releaseTag: release.tag_name }
    await writeResult(outputJsonPath, githubOutputPath, result)
    console.log(`[sync-gh-pages] Skipped: ${result.reason}`)
    return
  }
  if (release.prerelease && !allowPrerelease) {
    const result = { status: 'skipped', reason: 'Pre-release ignored (enable allow_prerelease to sync)', releaseTag: release.tag_name }
    await writeResult(outputJsonPath, githubOutputPath, result)
    console.log(`[sync-gh-pages] Skipped: ${result.reason}`)
    return
  }

  const selected = selectReleaseApkAsset(release.assets)
  if (!selected) {
    const attachedNames = (release.assets || []).map((a) => a.name).join(', ') || '(none)'
    const msg =
      `No matching standalone APK found on release ${release.tag_name}. ` +
      `Expected app-v2-default-release.v<versionName>.<versionCode>.apk or ` +
      `app-default-release.v<versionName>.<versionCode>.apk. Attached assets: ${attachedNames}`
    if (eventName === 'release') {
      const result = { status: 'skipped', reason: msg, releaseTag: release.tag_name }
      await writeResult(outputJsonPath, githubOutputPath, result)
      console.log(`::warning::${msg}`)
      return
    }
    throw new Error(msg)
  }

  const { asset, parsed } = selected
  console.log(
    `[sync-gh-pages] Matched standalone APK: ${parsed.githubAssetName} -> deployed as ${parsed.fileName} (v${parsed.versionName}, build ${parsed.versionCode})`,
  )

  const configPath = path.join(ghPagesDir, 'release-manifest.config.json')
  let existingVersionCode = null
  if (existsSync(configPath)) {
    const existingConfig = JSON.parse(await readFile(configPath, 'utf8'))
    existingVersionCode = existingConfig?.current?.versionCode ?? null
  }

  const progression = checkVersionProgression(parsed.versionCode, existingVersionCode, allowRollback)
  if (!progression.allowed) {
    const result = {
      status: 'skipped',
      reason: progression.reason,
      releaseTag: release.tag_name,
      versionCode: parsed.versionCode,
      currentVersionCode: existingVersionCode,
    }
    await writeResult(outputJsonPath, githubOutputPath, result)
    console.log(`[sync-gh-pages] Skipped: ${result.reason}`)
    return
  }

  const tempDir = await mkdtemp(path.join(os.tmpdir(), 'wenku8-release-sync-'))
  try {
    const tempApkPath = path.join(tempDir, parsed.fileName)
    console.log(`[sync-gh-pages] Downloading public APK from ${asset.browser_download_url} ...`)
    const downloadedSize = await downloadPublicApk(asset.browser_download_url, tempApkPath)
    if (typeof asset.size === 'number' && asset.size > 0 && downloadedSize !== asset.size) {
      throw new Error(`Downloaded size (${downloadedSize}) does not match GitHub asset.size (${asset.size})`)
    }
    const sha256 = await sha256File(tempApkPath)
    console.log(`[sync-gh-pages] Downloaded ${downloadedSize} bytes (sha256=${sha256})`)

    const sdkInfo = inspectApkWithAndroidSdk(
      tempApkPath,
      parsed.versionCode,
      parsed.versionName,
      skipSdkVerify,
    )
    if (sdkInfo.verifiedBySdk) {
      console.log(
        `[sync-gh-pages] SDK verification passed (build-tools ${sdkInfo.buildToolsVersion}): ` +
          `pkg=${sdkInfo.packageName}, cert=${sdkInfo.signerSha256.slice(0, 12)}..., ` +
          `REQUEST_INSTALL_PACKAGES=${sdkInfo.hasInstallPackagesPerm}`,
      )
    }

    const extractedNotes = extractReleaseNotes(release.body || '')
    const notesSc = notesScOverride || extractedNotes.notesSc
    const notesTc = notesTcOverride || extractedNotes.notesTc

    const notesScFile = path.join(tempDir, 'notes_sc.txt')
    const notesTcFile = path.join(tempDir, 'notes_tc.txt')
    await writeFile(notesScFile, notesSc, 'utf8')
    await writeFile(notesTcFile, notesTc, 'utf8')

    let retainedVersionCodes = []
    if (!dryRun) {
      const updateOutput = execFileSync(
        process.execPath,
        [
          updateScriptPath,
          '--apk',
          tempApkPath,
          '--version-code',
          String(parsed.versionCode),
          '--version-name',
          parsed.versionName,
          '--file-name',
          parsed.fileName,
          '--github-url',
          asset.browser_download_url,
          '--notes-sc-file',
          notesScFile,
          '--notes-tc-file',
          notesTcFile,
        ],
        { cwd: ghPagesDir, encoding: 'utf8' },
      )
      process.stdout.write(updateOutput)

      const updatedConfig = JSON.parse(await readFile(configPath, 'utf8'))
      retainedVersionCodes = (updatedConfig.retainedReleases || []).map((r) => r.versionCode)
    }

    const branchName = buildPrBranchName(parsed.versionName, parsed.versionCode)
    const prTitle = `chore(release): publish v${parsed.versionName} (build ${parsed.versionCode})`
    const result = {
      status: 'ready',
      releaseTag: release.tag_name,
      releaseUrl: release.html_url || `https://github.com/${repo}/releases/tag/${release.tag_name}`,
      versionCode: parsed.versionCode,
      versionName: parsed.versionName,
      githubAssetName: parsed.githubAssetName,
      fileName: parsed.fileName,
      githubUrl: asset.browser_download_url,
      sizeBytes: downloadedSize,
      sha256,
      retainedVersionCodes,
      branchName,
      prTitle,
      ...sdkInfo,
    }

    if (prBodyPath) {
      await writeFile(prBodyPath, buildPrBodyMarkdown(result), 'utf8')
    }
    await writeResult(outputJsonPath, githubOutputPath, result)
  } finally {
    await rm(tempDir, { recursive: true, force: true }).catch(() => {})
  }
}

const isDirectExecution =
  Boolean(process.argv[1]) && path.resolve(process.argv[1]) === path.resolve(fileURLToPath(import.meta.url))

if (isDirectExecution) {
  main().catch((err) => {
    console.error(`[sync-gh-pages] ERROR: ${err instanceof Error ? err.message : String(err)}`)
    process.exit(1)
  })
}
