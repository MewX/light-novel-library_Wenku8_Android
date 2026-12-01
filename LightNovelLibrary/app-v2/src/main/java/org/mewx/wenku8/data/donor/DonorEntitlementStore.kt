package org.mewx.wenku8.data.donor

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Persisted offline lease snapshot stored strictly in app-private storage and excluded from
 * `.wk8backup.zip` archives and Android Auto Backup.
 */
@Serializable
data class StoredDonorEntitlement(
    val token: String,
    val lastRenewalSuccessMs: Long,
    val lastRenewalAttemptMs: Long,
    val highWaterMarkEpochMs: Long,
)

/**
 * Atomic JSON store for [StoredDonorEntitlement] at `filesDir/donor_entitlement.json`.
 */
class DonorEntitlementStore(
    private val filesDir: File,
) {
    private val lock = Any()
    private val targetFile: File
        get() = File(filesDir, ENTITLEMENT_FILE_NAME)

    fun load(): StoredDonorEntitlement? = synchronized(lock) {
        val file = targetFile
        if (!file.isFile || file.length() <= 0L) return null
        return runCatching {
            JSON.decodeFromString(StoredDonorEntitlement.serializer(), file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    fun save(record: StoredDonorEntitlement) = synchronized(lock) {
        filesDir.mkdirs()
        val tmp = File(filesDir, "$ENTITLEMENT_FILE_NAME.tmp")
        val content = JSON.encodeToString(StoredDonorEntitlement.serializer(), record)
        tmp.writeText(content, Charsets.UTF_8)
        tmp.setReadable(false, false)
        tmp.setReadable(true, true)
        tmp.setWritable(false, false)
        tmp.setWritable(true, true)
        val dest = targetFile
        if (!tmp.renameTo(dest)) {
            dest.delete()
            check(tmp.renameTo(dest)) { "Unable to commit donor entitlement snapshot" }
        }
    }

    fun clear() = synchronized(lock) {
        targetFile.delete()
        File(filesDir, "$ENTITLEMENT_FILE_NAME.tmp").delete()
    }

    companion object {
        const val ENTITLEMENT_FILE_NAME: String = "donor_entitlement.json"
        private val JSON = Json { ignoreUnknownKeys = true }
    }
}
