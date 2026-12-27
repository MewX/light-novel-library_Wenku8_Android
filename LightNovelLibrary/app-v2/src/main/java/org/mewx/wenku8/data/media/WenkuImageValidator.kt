package org.mewx.wenku8.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import org.mewx.wenku8.data.remote.parser.WenkuXmlParsers
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.max

/**
 * Lightweight integrity & format validator for Wenku8 cover and chapter illustration assets.
 *
 * Prevents corrupt local cache deadlocks caused by:
 * 1. HTTP 200 non-image error responses (e.g. ISP captive portals, HTML error pages, or 8-byte GBK
 *    `"禁止访问"` text responses) being written permanently into `saves/imgs/` or `artbook_images/`.
 * 2. Truncated downloads (mid-stream TCP drops or OEM background worker kills) leaving partial
 *    JPEG/PNG/WebP/GIF files that fail decoding forever because offline-first fetchers blindly
 *    trust any non-empty file on disk.
 */
object WenkuImageValidator {

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(),
        0x50,
        0x4E,
        0x47,
        0x0D,
        0x0A,
        0x1A,
        0x0A,
    )
    private val IEND_BYTES = byteArrayOf(0x49, 0x45, 0x4E, 0x44)
    private val AVIF_HEIF_BRANDS = setOf("avif", "avis", "heic", "heix", "hevc", "mif1", "msf1")
    private val REJECTED_CONTENT_TYPE_PREFIXES = listOf(
        "text/",
        "application/json",
        "application/xml",
        "application/xhtml",
        "application/javascript",
        "application/problem+",
    )
    private val WENKU_COVER_URL_REGEX = Regex("/image/\\d+/(\\d+)/\\1s?\\.jpg", RegexOption.IGNORE_CASE)
    private const val MAX_REPAIR_DECODE_EDGE_PX = 4096
    private const val MAX_REPAIR_DECODE_PIXELS = 16_777_216L // 16 MP (~64 MiB ARGB_8888 ceiling)
    private const val REPAIR_JPEG_QUALITY = 95
    private const val MAX_JPEG_HEADER_MARKERS = 512

    /**
     * Returns `false` for explicitly non-image MIME types (`text/html`, `text/plain`, `application/xml`,
     * `application/json`, etc.) while allowing `image/` subtypes, `application/octet-stream`, or omitted headers.
     */
    fun isValidImageContentType(contentType: String?): Boolean {
        val normalized = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (normalized.isEmpty()) return true
        return REJECTED_CONTENT_TYPE_PREFIXES.none { prefix -> normalized.startsWith(prefix) }
    }

    /**
     * Checks only the leading magic bytes (<= 16 bytes) of a response stream.
     * Useful inside OkHttp interceptors (`response.peekBody(16)`) before the full body streams.
     */
    fun hasValidImageHeaderPrefix(head: ByteArray): Boolean {
        val headLen = head.size
        if (headLen < 2) return false
        // 1. JPEG: FF D8 FF
        if (headLen >= 3 &&
            (head[0].toInt() and 0xFF) == 0xFF &&
            (head[1].toInt() and 0xFF) == 0xD8 &&
            (head[2].toInt() and 0xFF) == 0xFF
        ) {
            return true
        }
        // 2. PNG: 8-byte magic
        if (headLen >= 8 && matchesPrefix(head, PNG_SIGNATURE)) {
            return true
        }
        // 3. GIF87a / GIF89a
        if (headLen >= 6) {
            val ascii6 = String(head, 0, 6, StandardCharsets.US_ASCII)
            if (ascii6 == "GIF87a" || ascii6 == "GIF89a") return true
        }
        // 4. WebP: RIFF....WEBP
        if (headLen >= 12 &&
            head[0] == 'R'.code.toByte() &&
            head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() &&
            head[3] == 'F'.code.toByte() &&
            head[8] == 'W'.code.toByte() &&
            head[9] == 'E'.code.toByte() &&
            head[10] == 'B'.code.toByte() &&
            head[11] == 'P'.code.toByte()
        ) {
            return true
        }
        // 5. BMP: "BM"
        if (head[0] == 'B'.code.toByte() && head[1] == 'M'.code.toByte()) {
            return true
        }
        // 6. AVIF / HEIF: ISO BMFF `ftyp` box with known image brand
        if (headLen >= 12 &&
            head[4] == 'f'.code.toByte() &&
            head[5] == 't'.code.toByte() &&
            head[6] == 'y'.code.toByte() &&
            head[7] == 'p'.code.toByte()
        ) {
            val brand = String(head, 8, 4, StandardCharsets.US_ASCII).lowercase(Locale.ROOT)
            if (brand in AVIF_HEIF_BRANDS) return true
        }
        return false
    }

    /**
     * Validates magic header & structural trailer bytes of an in-memory image payload (`< 0.1 ms`).
     * Rejects empty buffers, HTML/text error bodies, and truncated JPEG/PNG/GIF/WebP payloads.
     */
    fun hasValidImageStructure(bytes: ByteArray): Boolean {
        val totalLength = bytes.size.toLong()
        if (totalLength < 4L) return false
        val headLen = minOf(bytes.size, 32)
        val tailLen = minOf(bytes.size, 32)
        val head = bytes.copyOfRange(0, headLen)
        val tail = bytes.copyOfRange(bytes.size - tailLen, bytes.size)
        return validateHeaderAndTrailer(head, headLen, tail, tailLen, totalLength)
    }

    /**
     * Constant-time (`O(1)`, <= 64 bytes read) file-level magic header & structural trailer check.
     * Safe to invoke on multi-megabyte illustrations without allocating large byte arrays.
     */
    fun hasValidImageStructure(file: File): Boolean {
        if (!file.isFile || !file.canRead()) return false
        val totalLength = file.length()
        if (totalLength < 4L) return false
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val headLen = minOf(totalLength, 32L).toInt()
                val head = ByteArray(headLen)
                raf.readFully(head)

                val tailLen = minOf(totalLength, 32L).toInt()
                val tail = if (tailLen == headLen && totalLength <= 32L) {
                    head
                } else {
                    val buf = ByteArray(tailLen)
                    raf.seek(totalLength - tailLen)
                    raf.readFully(buf)
                    buf
                }
                validateHeaderAndTrailer(head, headLen, tail, tailLen, totalLength)
            }
        }.getOrDefault(false)
    }

    /**
     * Runs [hasValidImageStructure] AND Android's `BitmapFactory` bounds decode (`inJustDecodeBounds`)
     * to guarantee the file is genuinely decodable by Skia before displaying or committing to cache.
     */
    fun isDecodableBitmapFile(file: File): Boolean {
        if (!hasValidImageStructure(file)) return false
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            opts.outWidth > 0 && opts.outHeight > 0
        }.getOrDefault(false)
    }

    /**
     * Validates downloaded image bytes and, ONLY when [hasVerifiedContentLength] confirms the
     * origin delivered its full declared `Content-Length` without mid-stream truncation, repairs
     * structurally malformed upstream assets (e.g., origin-truncated JPEGs missing `FF D9` EOI or
     * trailing scan bytes, or files with oversized non-zero trailing junk) by decoding through
     * Skia's tolerant decoder and re-encoding into a canonical, strictly valid image payload.
     *
     * Normal structurally valid images return the original [bytes] untouched with zero re-encoding.
     * Mid-stream drops (`hasVerifiedContentLength == false`), HTML/text bodies, and header-only
     * undecodable JPEGs return `null`.
     */
    fun validateOrRepairCompleteUpstreamImageBytes(
        bytes: ByteArray,
        hasVerifiedContentLength: Boolean,
        contentType: String? = null,
    ): ByteArray? {
        if (!isValidImageContentType(contentType)) return null
        if (hasValidImageStructure(bytes)) return bytes
        if (!hasVerifiedContentLength) return null
        if (!hasValidImageHeaderPrefix(bytes)) return null
        if (isJpegHeader(bytes, bytes.size) && !hasJpegScanData(bytes)) return null

        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
            val sampleSize = computeBoundedRepairSampleSize(boundsOpts.outWidth, boundsOpts.outHeight)
                ?: return null
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
                ?: return null
            var activeBitmap: Bitmap = decoded
            try {
                if (activeBitmap.width <= 0 || activeBitmap.height <= 0) return null
                if (isJpegHeader(bytes, bytes.size)) {
                    val orientation = readExifOrientation(bytes)
                    activeBitmap = applyExifOrientationIfNeeded(activeBitmap, orientation)
                }
                val (format, quality) = selectRepairOutputFormat(bytes, bytes.size, activeBitmap)
                val out = ByteArrayOutputStream()
                if (!activeBitmap.compress(format, quality, out)) return null
                val repaired = out.toByteArray()
                repaired.takeIf { hasValidImageStructure(it) }
            } finally {
                if (!activeBitmap.isRecycled) {
                    activeBitmap.recycle()
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Attempts to normalize a `Content-Length`-verified upstream image file in place when strict
     * structural validation failed (e.g., an origin-truncated JPEG missing `FF D9` EOI or trailing
     * scan bytes). Callers MUST invoke this ONLY after confirming `HTTP 200`, valid image
     * `Content-Type`, and exact `writtenBytes == expectedContentLength` (`expectedContentLength > 0`).
     *
     * Replaces [file] atomically with a canonical re-encoded image that passes
     * [isDecodableBitmapFile] (ensuring Artbook tiling, offline caches, deep cleanup, and strict
     * external viewers all accept the file cleanly). Leaves [file] untouched and returns `false` if
     * the payload is non-image, lacks JPEG scan data, or cannot be decoded by Skia.
     */
    fun repairCompleteUpstreamImageFileInPlace(
        file: File,
        contentType: String? = null,
    ): Boolean {
        if (!file.isFile || !file.canRead() || file.length() < 4L) return false
        if (!isValidImageContentType(contentType)) return false
        if (isDecodableBitmapFile(file)) return true

        val head = readHeadBytes(file, 16) ?: return false
        if (!hasValidImageHeaderPrefix(head)) return false
        if (isJpegHeader(head, head.size) && !hasJpegScanData(file)) return false

        val parent = file.parentFile ?: return false
        val repairedTmp = File(parent, "${file.name}.${System.nanoTime()}.repair.tmp")
        var succeeded = false
        try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
            val sampleSize = computeBoundedRepairSampleSize(boundsOpts.outWidth, boundsOpts.outHeight)
                ?: return false
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
                ?: return false
            var activeBitmap: Bitmap = decoded
            try {
                if (activeBitmap.width <= 0 || activeBitmap.height <= 0) return false
                if (isJpegHeader(head, head.size)) {
                    val orientation = readExifOrientation(file)
                    activeBitmap = applyExifOrientationIfNeeded(activeBitmap, orientation)
                }
                val (format, quality) = selectRepairOutputFormat(head, head.size, activeBitmap)
                val compressed = FileOutputStream(repairedTmp).use { out ->
                    val ok = activeBitmap.compress(format, quality, out)
                    if (ok) out.fd.sync()
                    ok
                }
                if (!compressed || !isDecodableBitmapFile(repairedTmp)) return false
            } finally {
                if (!activeBitmap.isRecycled) {
                    activeBitmap.recycle()
                }
            }

            if (file.exists()) {
                file.delete()
            }
            if (!repairedTmp.renameTo(file)) {
                repairedTmp.copyTo(file, overwrite = true)
                repairedTmp.delete()
            }
            succeeded = isDecodableBitmapFile(file)
            return succeeded
        } catch (_: Throwable) {
            return false
        } finally {
            if (!succeeded && repairedTmp.exists()) {
                runCatching { repairedTmp.delete() }
            }
        }
    }

    /**
     * Walks JPEG marker segments from SOI (`FF D8`) to verify an `SOS` (`FF DA`) marker exists and
     * is followed by at least 1 byte of entropy-coded scan data (rejecting header-only stubs).
     */
    internal fun hasJpegScanData(bytes: ByteArray): Boolean {
        val len = bytes.size
        if (len < 4) return false
        if ((bytes[0].toInt() and 0xFF) != 0xFF || (bytes[1].toInt() and 0xFF) != 0xD8) {
            return false
        }
        var pos = 2
        var markersSeen = 0
        while (pos < len - 1 && markersSeen < MAX_JPEG_HEADER_MARKERS) {
            if ((bytes[pos].toInt() and 0xFF) != 0xFF) return false
            while (pos < len && (bytes[pos].toInt() and 0xFF) == 0xFF) {
                pos++
            }
            if (pos >= len) return false
            val marker = bytes[pos].toInt() and 0xFF
            pos++
            markersSeen++
            if (marker == 0x00 || marker == 0xD9) return false
            if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) continue
            if (pos + 2 > len) return false
            val segLen = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > len) return false
            if (marker == 0xDA) {
                return pos + segLen < len
            }
            pos += segLen
        }
        return false
    }

    /**
     * File-backed equivalent of [hasJpegScanData] that skips marker payloads via `seek()` without
     * loading large APP/ICC segments into heap memory.
     */
    internal fun hasJpegScanData(file: File): Boolean {
        if (!file.isFile || !file.canRead()) return false
        val totalLen = file.length()
        if (totalLen < 4L) return false
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                if (raf.readUnsignedByte() != 0xFF || raf.readUnsignedByte() != 0xD8) {
                    return@use false
                }
                var markersSeen = 0
                while (raf.filePointer < totalLen - 1L && markersSeen < MAX_JPEG_HEADER_MARKERS) {
                    var b = raf.readUnsignedByte()
                    if (b != 0xFF) return@use false
                    while (b == 0xFF) {
                        if (raf.filePointer >= totalLen) return@use false
                        b = raf.readUnsignedByte()
                    }
                    val marker = b
                    markersSeen++
                    if (marker == 0x00 || marker == 0xD9) return@use false
                    if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) continue
                    if (raf.filePointer + 2L > totalLen) return@use false
                    val segLen = raf.readUnsignedShort()
                    val segStart = raf.filePointer - 2L
                    if (segLen < 2 || segStart + segLen > totalLen) return@use false
                    if (marker == 0xDA) {
                        return@use segStart + segLen < totalLen
                    }
                    raf.seek(segStart + segLen)
                }
                false
            }
        }.getOrDefault(false)
    }

    private fun isJpegHeader(head: ByteArray, headLen: Int): Boolean =
        headLen >= 3 &&
            (head[0].toInt() and 0xFF) == 0xFF &&
            (head[1].toInt() and 0xFF) == 0xD8 &&
            (head[2].toInt() and 0xFF) == 0xFF

    private fun isPngHeader(head: ByteArray, headLen: Int): Boolean =
        headLen >= 8 && matchesPrefix(head, PNG_SIGNATURE)

    private fun readHeadBytes(file: File, maxLen: Int): ByteArray? = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val len = minOf(raf.length(), maxLen.toLong()).toInt()
            if (len <= 0) return@use null
            val buf = ByteArray(len)
            raf.readFully(buf)
            buf
        }
    }.getOrNull()

    private fun computeBoundedRepairSampleSize(width: Int, height: Int): Int? {
        if (width <= 0 || height <= 0) return null
        var sample = 1
        while (
            max(width / sample, height / sample) > MAX_REPAIR_DECODE_EDGE_PX ||
            (width / sample).toLong() * (height / sample).toLong() > MAX_REPAIR_DECODE_PIXELS
        ) {
            sample *= 2
        }
        return sample
    }

    private fun selectRepairOutputFormat(
        head: ByteArray,
        headLen: Int,
        bitmap: Bitmap,
    ): Pair<Bitmap.CompressFormat, Int> {
        if (isJpegHeader(head, headLen)) {
            return Bitmap.CompressFormat.JPEG to REPAIR_JPEG_QUALITY
        }
        if (isPngHeader(head, headLen) || bitmap.hasAlpha()) {
            return Bitmap.CompressFormat.PNG to 100
        }
        return Bitmap.CompressFormat.JPEG to REPAIR_JPEG_QUALITY
    }

    private fun readExifOrientation(bytes: ByteArray): Int = runCatching {
        ByteArrayInputStream(bytes).use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun readExifOrientation(file: File): Int = runCatching {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun applyExifOrientationIfNeeded(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            else -> return bitmap
        }
        val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (transformed !== bitmap && !bitmap.isRecycled) {
            bitmap.recycle()
        }
        return transformed
    }

    /**
     * Removes any cached local copies (permanent `saves/imgs/`, `imgs/`, temporary `artbook_images/`,
     * and Coil 3 `MemoryCache`/`DiskCache` entries) associated with [imageUrl] so subsequent loads
     * fetch a clean copy from the network.
     */
    fun purgeCachedImageForUrl(
        imageUrl: String,
        storageRoots: List<File>,
        cacheRoot: File? = null,
        appContext: Context? = null,
        includePermanentOfflineFiles: Boolean = true,
    ) {
        val trimmed = imageUrl.trim()
        if (trimmed.isEmpty()) return

        val legacyFileName = WenkuXmlParsers.generateLegacyImageFileName(trimmed)
        val coverAid = WENKU_COVER_URL_REGEX.find(trimmed)?.groupValues?.getOrNull(1)

        if (includePermanentOfflineFiles) {
            for (root in storageRoots) {
                if (legacyFileName.isNotEmpty()) {
                    runCatching { File(root, "saves/imgs/$legacyFileName").takeIf { it.isFile }?.delete() }
                    runCatching { File(root, "imgs/$legacyFileName").takeIf { it.isFile }?.delete() }
                }
                if (!coverAid.isNullOrEmpty()) {
                    runCatching { File(root, "saves/imgs/$coverAid.jpg").takeIf { it.isFile }?.delete() }
                    runCatching { File(root, "imgs/$coverAid.jpg").takeIf { it.isFile }?.delete() }
                }
            }
        }

        if (cacheRoot != null && legacyFileName.isNotEmpty()) {
            runCatching {
                File(File(cacheRoot, WenkuImageRequests.ARTBOOK_CACHE_DIR_NAME), legacyFileName)
                    .takeIf { it.isFile }
                    ?.delete()
            }
        }

        if (appContext != null) {
            evictCoilCachesForUrl(appContext, trimmed)
        }
    }

    /**
     * Evicts canonical and raw cache keys for [imageUrl] from Coil 3's `MemoryCache` and `DiskCache`.
     */
    fun evictCoilCachesForUrl(appContext: Context, imageUrl: String) {
        val trimmed = imageUrl.trim()
        if (trimmed.isEmpty()) return
        val keys = listOfNotNull(
            WenkuImageRequests.canonicalIllustrationCacheKey(trimmed),
            WenkuImageRequests.canonicalCacheKeyForUrl(trimmed),
            trimmed,
        ).distinct()
        runCatching {
            val loader = SingletonImageLoader.get(appContext)
            val memCache = loader.memoryCache
            val diskCache = loader.diskCache
            for (key in keys) {
                memCache?.remove(MemoryCache.Key(key))
                diskCache?.remove(key)
            }
        }
    }

    private fun validateHeaderAndTrailer(
        head: ByteArray,
        headLen: Int,
        tail: ByteArray,
        tailLen: Int,
        totalLength: Long,
    ): Boolean {
        // 1. JPEG: SOI (FF D8 FF) + EOI (FF D9) allowing minor trailing zero/whitespace padding
        if (headLen >= 3 &&
            (head[0].toInt() and 0xFF) == 0xFF &&
            (head[1].toInt() and 0xFF) == 0xD8 &&
            (head[2].toInt() and 0xFF) == 0xFF
        ) {
            return hasJpegEoiTrailer(tail, tailLen)
        }

        // 2. PNG: 8-byte magic + IEND chunk near EOF
        if (headLen >= 8 && matchesPrefix(head, PNG_SIGNATURE)) {
            return totalLength >= 20L && containsSubsequence(tail, tailLen, IEND_BYTES)
        }

        // 3. GIF: GIF87a / GIF89a + 0x3B trailer
        if (headLen >= 6) {
            val ascii6 = String(head, 0, 6, StandardCharsets.US_ASCII)
            if (ascii6 == "GIF87a" || ascii6 == "GIF89a") {
                return hasGifTrailer(tail, tailLen)
            }
        }

        // 4. WebP: RIFF <le32 size> WEBP and actual file length >= declared RIFF chunk size + 8
        if (headLen >= 12 &&
            head[0] == 'R'.code.toByte() &&
            head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() &&
            head[3] == 'F'.code.toByte() &&
            head[8] == 'W'.code.toByte() &&
            head[9] == 'E'.code.toByte() &&
            head[10] == 'B'.code.toByte() &&
            head[11] == 'P'.code.toByte()
        ) {
            val riffPayloadSize = (head[4].toLong() and 0xFFL) or
                ((head[5].toLong() and 0xFFL) shl 8) or
                ((head[6].toLong() and 0xFFL) shl 16) or
                ((head[7].toLong() and 0xFFL) shl 24)
            return riffPayloadSize >= 4L && totalLength >= riffPayloadSize + 8L
        }

        // 5. BMP: "BM" + >= 14-byte header
        if (headLen >= 2 &&
            head[0] == 'B'.code.toByte() &&
            head[1] == 'M'.code.toByte()
        ) {
            return totalLength >= 14L
        }

        // 6. AVIF / HEIF: ISO BMFF `ftyp` box with known image brand
        if (headLen >= 12 &&
            head[4] == 'f'.code.toByte() &&
            head[5] == 't'.code.toByte() &&
            head[6] == 'y'.code.toByte() &&
            head[7] == 'p'.code.toByte()
        ) {
            val brand = String(head, 8, 4, StandardCharsets.US_ASCII).lowercase(Locale.ROOT)
            return totalLength >= 16L && brand in AVIF_HEIF_BRANDS
        }

        return false
    }

    private fun hasJpegEoiTrailer(tail: ByteArray, tailLen: Int): Boolean {
        var end = tailLen - 1
        var skippedPadding = 0
        while (end >= 1 && skippedPadding < 16 && isIgnorableTrailingByte(tail[end])) {
            end--
            skippedPadding++
        }
        if (end < 1) return false
        return (tail[end - 1].toInt() and 0xFF) == 0xFF &&
            (tail[end].toInt() and 0xFF) == 0xD9
    }

    private fun hasGifTrailer(tail: ByteArray, tailLen: Int): Boolean {
        var end = tailLen - 1
        var skippedPadding = 0
        while (end >= 0 && skippedPadding < 16 && isIgnorableTrailingByte(tail[end])) {
            end--
            skippedPadding++
        }
        return end >= 0 && (tail[end].toInt() and 0xFF) == 0x3B
    }

    private fun isIgnorableTrailingByte(b: Byte): Boolean {
        val v = b.toInt() and 0xFF
        return v == 0x00 || v == 0x09 || v == 0x0A || v == 0x0D || v == 0x20
    }

    private fun matchesPrefix(data: ByteArray, prefix: ByteArray): Boolean {
        if (data.size < prefix.size) return false
        for (i in prefix.indices) {
            if (data[i] != prefix[i]) return false
        }
        return true
    }

    private fun containsSubsequence(data: ByteArray, length: Int, needle: ByteArray): Boolean {
        if (needle.isEmpty() || length < needle.size) return false
        val limit = length - needle.size
        for (i in 0..limit) {
            var matched = true
            for (j in needle.indices) {
                if (data[i + j] != needle[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return true
        }
        return false
    }
}
