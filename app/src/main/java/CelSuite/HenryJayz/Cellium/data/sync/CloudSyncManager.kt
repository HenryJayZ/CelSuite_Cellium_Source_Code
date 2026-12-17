package CelSuite.HenryJayz.Cellium.data.sync

import android.content.Context
import android.util.Base64
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import CelSuite.HenryJayz.Cellium.R
import CelSuite.HenryJayz.Cellium.core.CelliumPreferences
import CelSuite.HenryJayz.Cellium.core.DevLogBuffer
import CelSuite.HenryJayz.Cellium.core.PreferencesStore
import CelSuite.HenryJayz.Cellium.data.local.CelliumDao
import CelSuite.HenryJayz.Cellium.data.local.CustomPersonaEntity
import CelSuite.HenryJayz.Cellium.data.local.MemoryEntity
import CelSuite.HenryJayz.Cellium.data.local.MessageEntity
import CelSuite.HenryJayz.Cellium.data.local.PromptTemplateEntity
import CelSuite.HenryJayz.Cellium.data.local.ProviderProfileEntity
import CelSuite.HenryJayz.Cellium.data.local.SessionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class CloudSyncMode {
    MERGE_BOTH,
    KEEP_LOCAL_REPLACE_CLOUD,
    KEEP_CLOUD_REPLACE_LOCAL,
}

@Serializable
private data class ArchivedMessagePayload(
    val id: String,
    val sessionId: String,
    val parentId: String? = null,
    val role: String = "assistant",
    val speakerLabel: String = "",
    val content: String = "",
    val thought: String = "",
    val preToolContent: String = "",
    val toolPillsJson: String = "",
    val mood: String = "idle",
    val providerName: String = "",
    val modelName: String = "",
    val tokenEstimate: Long = 0L,
    val latencyMs: Long = 0L,
    val tokensPerSec: Float = 0f,
    val estimatedCostUsd: Double = 0.0,
    val isCompactSummary: Boolean = false,
    val createdAtMs: Long = 0L,
)

@Serializable
private data class ArchivedSessionPayload(
    val id: String,
    val title: String,
    val personaId: String = "default",
    val providerId: String = "preset_pollinations_free",
    val modelName: String = "",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val isArena: Boolean = false,
    val arenaProviderA: String = "preset_pollinations_free",
    val arenaModelA: String = "openai-fast",
    val arenaPersonaA: String = "default",
    val arenaProviderB: String = "preset_pollinations_free",
    val arenaModelB: String = "openai-fast",
    val arenaPersonaB: String = "celeste",
    val arenaParticipantsJson: String = "",
    val activeLeafId: String = "",
    val messageCount: Int = 0,
    val tokenCount: Long = 0L,
    val lastMessagePreview: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val messages: List<ArchivedMessagePayload> = emptyList(),
)

@Serializable
private data class ChatArchiveBundle(
    val version: Int = 1,
    val createdAtMs: Long = System.currentTimeMillis(),
    val sessions: List<ArchivedSessionPayload> = emptyList(),
)

data class SyncReport(
    val uploadedSessions: Int = 0,
    val downloadedSessions: Int = 0,
    val syncedProviders: Int = 0,
    val syncedPersonas: Int = 0,
    val syncedMemories: Int = 0,
    val syncedTemplates: Int = 0,
    val usedBytes: Long = 0L,
    val quotaBytes: Long = CloudSyncManager.USER_QUOTA_BYTES,
    val rawUncompressedBytes: Long = 0L,
    val isUnlimited: Boolean = false,
    val quotaExceeded: Boolean = false,
    val oversizedChats: List<CloudStorageItem> = emptyList(),
    val message: String = "",
    val storageSummary: CloudStorageSummary? = null,
)

data class CloudStorageItem(
    val collection: String, // "archive_session", "sessions", "archives", "providers", "personas", "memories", "templates", "account"
    val docId: String,
    val title: String,
    val subtitle: String,
    val sizeBytes: Long,
    val isExcludedFromSync: Boolean = false,
)

data class CloudStorageSummary(
    val usedBytes: Long = 0L,
    val quotaBytes: Long = CloudSyncManager.USER_QUOTA_BYTES,
    val rawBytes: Long = 0L,
    val isUnlimited: Boolean = false,
    val tierLabel: String = "Free",
    val items: List<CloudStorageItem> = emptyList(),
)

/**
 * Compressed Archive Cloud Sync Manager:
 * - Compresses synced chats via Deflate-9 ZIP into temporary local archive files, uploads compact
 *   Base64 archive chunks to `/users/{uid}/archives/{archiveId}`, and deletes temp files immediately.
 * - Unzips & restores seamlessly on download with full backward compatibility for legacy `sessions`.
 * - Enforces tiered quotas (Free vs Cellium+), per-chat "Exclude from Sync", and Owner "No Limit"
 *   strictly when signed in as `hnryjyz@gmail.com`.
 */
class CloudSyncManager(
    private val context: Context,
    private val dao: CelliumDao,
    private val prefsStore: PreferencesStore,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private val databaseId: String by lazy {
        runCatching { context.getString(R.string.firestore_database_id).trim() }.getOrDefault("")
    }

    private val db: FirebaseFirestore by lazy {
        val app = FirebaseApp.getInstance()
        if (databaseId.isNotEmpty() && databaseId != "(default)") {
            FirebaseFirestore.getInstance(app, databaseId)
        } else {
            FirebaseFirestore.getInstance(app)
        }
    }

    companion object {
        const val OWNER_EMAIL = "hnryjyz@gmail.com"
        const val FIREBASE_SPARK_TOTAL_BYTES: Long = 1_073_741_824L
        const val USER_QUOTA_BYTES: Long = 1_163_919L // Free tier: 1.11 MB compressed
        const val CELLIUM_PLUS_QUOTA_BYTES: Long = 5_242_880L // Cellium+ tier: 5.0 MB compressed
        private const val ARCHIVE_FORMAT_V1 = "zip_deflate9_v1"
        private const val ARCHIVE_CHUNK_MAX_CHARS = 480_000

        fun isOwnerAccount(email: String?): Boolean =
            !email.isNullOrBlank() && email.trim().equals(OWNER_EMAIL, ignoreCase = true)

        fun resolveEffectiveQuota(prefs: CelliumPreferences, email: String?): Triple<Long, Boolean, String> {
            val isOwner = isOwnerAccount(email)
            if (isOwner && prefs.ownerUnlimitedStorage) {
                return Triple(Long.MAX_VALUE, true, "Owner (No Limit)")
            }
            return if (prefs.cloudStorageTier == "cellium_plus") {
                Triple(CELLIUM_PLUS_QUOTA_BYTES, false, "Cellium+")
            } else {
                Triple(USER_QUOTA_BYTES, false, "Free")
            }
        }

        private val DOC_ID_BAD_CHARS = Regex("[^a-zA-Z0-9_.\\-]")

        private fun safeDocId(raw: String, fallbackPrefix: String): String {
            val cleaned = DOC_ID_BAD_CHARS.replace(raw.trim(), "_").take(150)
            return cleaned.ifBlank { "${fallbackPrefix}_${System.currentTimeMillis()}" }
        }

        private fun estimateDocBytes(data: Map<String, Any>?): Long {
            if (data == null) return 64L
            var sum = 64L
            data.forEach { (k, v) ->
                sum += k.toByteArray().size + v.toString().toByteArray().size + 16L
            }
            return sum
        }
    }

    /**
     * Compresses [rawJson] into a temporary Deflate-9 ZIP file inside app cache, returns the
     * compressed bytes, and immediately deletes the temporary archive file in `finally`.
     */
    private fun zipJsonToTempBytes(rawJson: String): ByteArray {
        val tempFile = File.createTempFile("cel_sync_up_", ".zip", context.cacheDir)
        try {
            FileOutputStream(tempFile).use { fos ->
                ZipOutputStream(fos).use { zos ->
                    zos.setLevel(Deflater.BEST_COMPRESSION)
                    zos.putNextEntry(ZipEntry("chats.json"))
                    zos.write(rawJson.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }
            return tempFile.readBytes()
        } finally {
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }

    /**
     * Writes [zipBytes] to a temporary local ZIP file, extracts `chats.json`, and deletes the
     * temporary file immediately in `finally`.
     */
    private fun unzipTempBytesToJson(zipBytes: ByteArray): String? {
        val tempFile = File.createTempFile("cel_sync_dn_", ".zip", context.cacheDir)
        try {
            tempFile.writeBytes(zipBytes)
            FileInputStream(tempFile).use { fis ->
                ZipInputStream(fis).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && entry.name.endsWith(".json")) {
                            return zis.readBytes().toString(Charsets.UTF_8)
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            return null
        } finally {
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }

    private fun estimateSingleSessionCompressedBytes(session: ArchivedSessionPayload): Long {
        val raw = runCatching { json.encodeToString(session) }.getOrDefault("{}")
        return runCatching { zipJsonToTempBytes(raw).size.toLong() }.getOrElse { (raw.length / 4L).coerceAtLeast(128L) }
    }

    suspend fun hasCloudData(): Boolean = withContext(Dispatchers.IO) {
        val user = Firebase.auth.currentUser ?: return@withContext false
        val userDoc = db.collection("users").document(user.uid)
        runCatching {
            user.getIdToken(false).await()
            val acc = userDoc.collection("account").document("profile_state").get(Source.SERVER).await()
            if (acc.exists()) return@runCatching true
            val archives = userDoc.collection("archives").limit(1).get(Source.SERVER).await()
            if (!archives.isEmpty) return@runCatching true
            val sessions = userDoc.collection("sessions").limit(1).get(Source.SERVER).await()
            if (!sessions.isEmpty) return@runCatching true
            val providers = userDoc.collection("providers").limit(1).get(Source.SERVER).await()
            !providers.isEmpty
        }.getOrDefault(false)
    }

    private suspend fun getDocWithFallback(ref: com.google.firebase.firestore.DocumentReference) =
        runCatching { ref.get(Source.SERVER).await() }.getOrElse { ref.get(Source.DEFAULT).await() }

    private suspend fun getColWithFallback(ref: com.google.firebase.firestore.CollectionReference) =
        runCatching { ref.get(Source.SERVER).await() }.getOrElse { ref.get(Source.DEFAULT).await() }

    private suspend fun readRemoteArchiveBundle(
        userDoc: com.google.firebase.firestore.DocumentReference,
    ): Triple<ChatArchiveBundle?, Long, Long> {
        val archiveDocs = runCatching { getColWithFallback(userDoc.collection("archives")) }
            .getOrNull()?.documents?.filter { it.id.startsWith("chat_bundle_") }.orEmpty()
        val chunkDocs = if (archiveDocs.isNotEmpty()) {
            archiveDocs.sortedBy { (it.getLong("chunkIndex") ?: 0L).toInt() }
        } else {
            // Fallback: check account/chat_archive_* chunks (works even before rules redeploy!)
            runCatching { getColWithFallback(userDoc.collection("account")) }
                .getOrNull()?.documents?.filter { it.id.startsWith("chat_archive_") }
                ?.sortedBy { (it.getLong("chunkIndex") ?: 0L).toInt() }
                .orEmpty()
        }
        if (chunkDocs.isEmpty()) return Triple(null, 0L, 0L)

        var compressedBytes = 0L
        var rawBytes = 0L
        val b64 = StringBuilder()
        for (d in chunkDocs) {
            val payload = d.getString("payload").orEmpty()
            b64.append(payload)
            compressedBytes += (d.getLong("compressedBytes") ?: payload.length.toLong())
            rawBytes = maxOf(rawBytes, d.getLong("rawBytes") ?: 0L)
        }
        val zipBytes = runCatching { Base64.decode(b64.toString(), Base64.NO_WRAP) }.getOrNull()
            ?: return Triple(null, compressedBytes, rawBytes)
        val extractedJson = runCatching { unzipTempBytesToJson(zipBytes) }.getOrNull()
            ?: return Triple(null, zipBytes.size.toLong(), rawBytes)
        val bundle = runCatching { json.decodeFromString<ChatArchiveBundle>(extractedJson) }.getOrNull()
        return Triple(bundle, zipBytes.size.toLong(), maxOf(rawBytes, extractedJson.toByteArray().size.toLong()))
    }

    suspend fun inspectCloudStorage(currentPrefsOverride: CelliumPreferences? = null): Result<CloudStorageSummary> = withContext(Dispatchers.IO) {
        val user = Firebase.auth.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Sign in with Google first to inspect cloud storage."))
        val prefs = currentPrefsOverride ?: runCatching { prefsStore.preferencesFlow.first() }.getOrDefault(CelliumPreferences())
        val (quotaBytes, isUnlimited, tierLabel) = resolveEffectiveQuota(prefs, user.email)
        val userDoc = db.collection("users").document(user.uid)

        runCatching {
            runCatching { user.getIdToken(false).await() }
            val items = mutableListOf<CloudStorageItem>()
            var totalBytes = 0L
            var totalRawBytes = 0L

            runCatching {
                val accDoc = getDocWithFallback(userDoc.collection("account").document("profile_state"))
                if (accDoc.exists()) {
                    val sz = estimateDocBytes(accDoc.data)
                    totalBytes += sz
                    totalRawBytes += sz
                    items.add(CloudStorageItem("account", "profile_state", "Preferences, Stars & Stats", "Theme, voice, starred models, usage stats", sz))
                }
            }.onFailure { DevLogBuffer.add("WARN", "CloudStorage", "Account read skipped: ${it.localizedMessage}") }

            runCatching {
                val provSnap = getColWithFallback(userDoc.collection("providers"))
                for (d in provSnap.documents) {
                    val sz = estimateDocBytes(d.data)
                    totalBytes += sz
                    totalRawBytes += sz
                    items.add(
                        CloudStorageItem(
                            collection = "providers",
                            docId = d.id,
                            title = "Provider: ${d.getString("name") ?: d.id}",
                            subtitle = d.getString("selectedModel").orEmpty().ifBlank { "Saved API profile" },
                            sizeBytes = sz,
                        )
                    )
                }
            }.onFailure { DevLogBuffer.add("WARN", "CloudStorage", "Providers read skipped: ${it.localizedMessage}") }

            // Compressed ZIP chat archives (Deflate-9)
            val archiveSessionIds = mutableSetOf<String>()
            runCatching {
                val (bundle, zipBytes, rawArchiveBytes) = readRemoteArchiveBundle(userDoc)
                if (bundle != null && bundle.sessions.isNotEmpty()) {
                    totalBytes += zipBytes
                    totalRawBytes += rawArchiveBytes
                    val totalCharWeight = bundle.sessions.sumOf { s ->
                        (s.title.length + s.messages.sumOf { it.content.length + it.thought.length + 32 }).coerceAtLeast(64)
                    }.coerceAtLeast(1)
                    for (s in bundle.sessions) {
                        archiveSessionIds.add(s.id)
                        val weight = (s.title.length + s.messages.sumOf { it.content.length + it.thought.length + 32 }).coerceAtLeast(64)
                        val shareBytes = ((zipBytes.toDouble() * weight.toDouble()) / totalCharWeight.toDouble()).toLong().coerceAtLeast(64L)
                        items.add(
                            CloudStorageItem(
                                collection = "archive_session",
                                docId = s.id,
                                title = "Chat (ZIP): ${s.title.ifBlank { "Untitled" }}",
                                subtitle = "${s.messages.size} msgs · compressed",
                                sizeBytes = shareBytes,
                                isExcludedFromSync = s.id in prefs.excludedSyncSessionIds,
                            )
                        )
                    }
                }
            }.onFailure { DevLogBuffer.add("WARN", "CloudStorage", "Archive read skipped: ${it.localizedMessage}") }

            // Legacy uncompressed sessions (if any remain before migration)
            runCatching {
                val sessSnap = getColWithFallback(userDoc.collection("sessions"))
                val sessItems = coroutineScope {
                    sessSnap.documents.chunked(8).flatMap { chunk ->
                        chunk.map { d ->
                            async {
                                var sz = estimateDocBytes(d.data)
                                val msgCount = runCatching {
                                    val msgs = getColWithFallback(userDoc.collection("sessions").document(d.id).collection("messages"))
                                    msgs.documents.forEach { m -> sz += estimateDocBytes(m.data) }
                                    msgs.size()
                                }.getOrElse {
                                    (d.getLong("messageCount") ?: 0L).toInt()
                                }
                                CloudStorageItem(
                                    collection = "sessions",
                                    docId = d.id,
                                    title = "Chat (Legacy): ${d.getString("title") ?: "Untitled"}",
                                    subtitle = "$msgCount messages · tap Sync Now to compress",
                                    sizeBytes = sz,
                                    isExcludedFromSync = d.id in prefs.excludedSyncSessionIds,
                                )
                            }
                        }.awaitAll()
                    }
                }
                sessItems.forEach { item ->
                    totalBytes += item.sizeBytes
                    totalRawBytes += item.sizeBytes
                    items.add(item)
                }
            }.onFailure { DevLogBuffer.add("WARN", "CloudStorage", "Sessions read skipped: ${it.localizedMessage}") }

            runCatching {
                val perSnap = getColWithFallback(userDoc.collection("personas"))
                for (d in perSnap.documents) {
                    val sz = estimateDocBytes(d.data)
                    totalBytes += sz
                    totalRawBytes += sz
                    items.add(CloudStorageItem("personas", d.id, "Persona: ${d.getString("name") ?: d.id}", d.getString("tagline").orEmpty(), sz))
                }
            }.onFailure { DevLogBuffer.add("WARN", "CloudStorage", "Personas read skipped: ${it.localizedMessage}") }

            runCatching {
                val memSnap = getColWithFallback(userDoc.collection("memories"))
                for (d in memSnap.documents) {
                    val sz = estimateDocBytes(d.data)
                    totalBytes += sz
                    totalRawBytes += sz
                    items.add(CloudStorageItem("memories", d.id, "Memory: ${d.getString("title") ?: d.id}", d.getString("content").orEmpty().take(60), sz))
                }
            }.onFailure { DevLogBuffer.add("WARN", "CloudStorage", "Memories read skipped: ${it.localizedMessage}") }

            runCatching {
                val tplSnap = getColWithFallback(userDoc.collection("templates"))
                for (d in tplSnap.documents) {
                    val sz = estimateDocBytes(d.data)
                    totalBytes += sz
                    totalRawBytes += sz
                    items.add(CloudStorageItem("templates", d.id, "Command: ${d.getString("slashKey") ?: d.id}", d.getString("title").orEmpty(), sz))
                }
            }.onFailure { DevLogBuffer.add("WARN", "CloudStorage", "Templates read skipped: ${it.localizedMessage}") }

            CloudStorageSummary(
                usedBytes = totalBytes,
                quotaBytes = quotaBytes,
                rawBytes = totalRawBytes,
                isUnlimited = isUnlimited,
                tierLabel = tierLabel,
                items = items.sortedByDescending { it.sizeBytes },
            )
        }
    }

    suspend fun deleteCloudItem(collection: String, docId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val user = Firebase.auth.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Not signed in."))
        val userDoc = db.collection("users").document(user.uid)
        runCatching {
            user.getIdToken(false).await()
            when (collection) {
                "archive_session" -> {
                    val (bundle, _, _) = readRemoteArchiveBundle(userDoc)
                    if (bundle != null) {
                        val remaining = bundle.sessions.filterNot { it.id == docId }
                        uploadCompressedArchive(user.uid, userDoc, remaining)
                    }
                    // Also exclude from future sync so local copy isn't immediately re-uploaded unless user re-enables
                    prefsStore.toggleExcludedSyncSession(docId, true)
                }
                "sessions" -> {
                    val msgs = userDoc.collection("sessions").document(docId).collection("messages").get(Source.SERVER).await()
                    msgs.documents.forEach { it.reference.delete().await() }
                    userDoc.collection("sessions").document(docId).delete().await()
                }
                else -> {
                    userDoc.collection(collection).document(docId).delete().await()
                }
            }
            DevLogBuffer.add("INFO", "CloudSync", "Deleted cloud item $collection/$docId")
        }
    }

    private suspend fun deleteLegacySessionsCollection(userDoc: com.google.firebase.firestore.DocumentReference) {
        runCatching {
            val sessions = userDoc.collection("sessions").get(Source.SERVER).await()
            for (s in sessions.documents) {
                val msgs = s.reference.collection("messages").get(Source.SERVER).await()
                msgs.documents.forEach { it.reference.delete().await() }
                s.reference.delete().await()
            }
        }
    }

    private suspend fun deleteArchiveChunks(userDoc: com.google.firebase.firestore.DocumentReference) {
        runCatching {
            val snap = userDoc.collection("archives").get(Source.SERVER).await()
            snap.documents.forEach { it.reference.delete().await() }
        }
        runCatching {
            val accSnap = userDoc.collection("account").get(Source.SERVER).await()
            accSnap.documents.filter { it.id.startsWith("chat_archive_") }.forEach { it.reference.delete().await() }
        }
    }

    private suspend fun uploadCompressedArchive(
        uid: String,
        userDoc: com.google.firebase.firestore.DocumentReference,
        sessions: List<ArchivedSessionPayload>,
    ): Pair<Long, Long> {
        deleteArchiveChunks(userDoc)
        if (sessions.isEmpty()) return 0L to 0L

        val bundle = ChatArchiveBundle(version = 1, createdAtMs = System.currentTimeMillis(), sessions = sessions)
        val rawJson = json.encodeToString(bundle)
        val rawBytes = rawJson.toByteArray(Charsets.UTF_8).size.toLong()
        val zipBytes = zipJsonToTempBytes(rawJson)
        val b64 = Base64.encodeToString(zipBytes, Base64.NO_WRAP)
        val chunks = b64.chunked(ARCHIVE_CHUNK_MAX_CHARS)
        val nowMs = System.currentTimeMillis()

        var useAccountFallback = false
        chunks.forEachIndexed { idx, chunkStr ->
            val payloadMap = mapOf(
                "userId" to uid,
                "format" to ARCHIVE_FORMAT_V1,
                "chunkIndex" to idx,
                "chunkCount" to chunks.size,
                "rawBytes" to rawBytes,
                "compressedBytes" to zipBytes.size.toLong(),
                "sessionCount" to sessions.size,
                "payload" to chunkStr,
                "updatedAtMs" to nowMs,
            )
            if (!useAccountFallback) {
                val primaryResult = runCatching {
                    userDoc.collection("archives").document("chat_bundle_$idx").set(payloadMap).await()
                }
                if (primaryResult.isFailure) {
                    useAccountFallback = true
                    userDoc.collection("account").document("chat_archive_$idx").set(payloadMap).await()
                }
            } else {
                userDoc.collection("account").document("chat_archive_$idx").set(payloadMap).await()
            }
        }
        return zipBytes.size.toLong() to rawBytes
    }

    private suspend fun wipeAllCloudData(uid: String) {
        val userDoc = db.collection("users").document(uid)
        deleteLegacySessionsCollection(userDoc)
        deleteArchiveChunks(userDoc)
        listOf("providers", "personas", "memories", "templates", "account").forEach { col ->
            val snap = userDoc.collection(col).get(Source.SERVER).await()
            snap.documents.forEach { it.reference.delete().await() }
        }
    }

    suspend fun syncNow(
        currentPrefs: CelliumPreferences,
        mode: CloudSyncMode = CloudSyncMode.MERGE_BOTH,
    ): Result<SyncReport> = withContext(Dispatchers.IO) {
        val user = Firebase.auth.currentUser
            ?: return@withContext Result.failure(
                IllegalStateException("Guest Mode active. Sign in with Google in Settings to sync your keys, stars, and chats.")
            )
        val uid = user.uid
        val userDoc = db.collection("users").document(uid)
        val (quotaBytes, isUnlimited, tierLabel) = resolveEffectiveQuota(currentPrefs, user.email)

        runCatching {
            user.getIdToken(false).await()

            if (mode == CloudSyncMode.KEEP_LOCAL_REPLACE_CLOUD) {
                wipeAllCloudData(uid)
            } else if (mode == CloudSyncMode.KEEP_CLOUD_REPLACE_LOCAL) {
                dao.deleteAllMessages()
                dao.deleteAllSessions()
                dao.deleteAllMemories()
                dao.deleteAllPersonas()
                dao.deleteAllPromptTemplates()
            }

            var byteBudgetRemaining = if (isUnlimited) Long.MAX_VALUE / 4 else quotaBytes
            val allowDownload = mode != CloudSyncMode.KEEP_LOCAL_REPLACE_CLOUD
            val allowUpload = mode != CloudSyncMode.KEEP_CLOUD_REPLACE_LOCAL

            // 1. Providers & API Keys
            var deltaProviders = 0
            val localProviders = dao.getAllProviders().associateBy { it.id }
            val remoteProvSnap = userDoc.collection("providers").get(Source.SERVER).await()
            val remoteProvMap = remoteProvSnap.documents.associateBy { it.id }

            if (allowDownload) {
                for (doc in remoteProvSnap.documents) {
                    val id = doc.id
                    val remoteUpdated = doc.getLong("updatedAtMs") ?: 0L
                    val remoteKey = doc.getString("apiKey").orEmpty()
                    val local = localProviders[id]
                    if (mode == CloudSyncMode.KEEP_CLOUD_REPLACE_LOCAL || local == null || remoteUpdated > local.updatedAtMs || (local.apiKey.isBlank() && remoteKey.isNotBlank())) {
                        dao.upsertProvider(
                            ProviderProfileEntity(
                                id = id,
                                name = doc.getString("name").orEmpty().ifBlank { local?.name ?: id },
                                badge = doc.getString("badge") ?: local?.badge ?: "sparkle",
                                protocol = doc.getString("protocol") ?: local?.protocol ?: "openai",
                                baseUrl = doc.getString("baseUrl") ?: local?.baseUrl.orEmpty(),
                                apiKey = remoteKey.ifBlank { local?.apiKey.orEmpty() },
                                selectedModel = doc.getString("selectedModel") ?: local?.selectedModel.orEmpty(),
                                cachedModelsJson = doc.getString("cachedModelsJson") ?: local?.cachedModelsJson ?: "[]",
                                temperature = (doc.getDouble("temperature") ?: local?.temperature?.toDouble() ?: 0.7).toFloat(),
                                topP = (doc.getDouble("topP") ?: local?.topP?.toDouble() ?: 0.95).toFloat(),
                                maxTokens = (doc.getLong("maxTokens") ?: local?.maxTokens?.toLong() ?: 2048L).toInt(),
                                requiresKey = doc.getBoolean("requiresKey") ?: local?.requiresKey ?: true,
                                isCustom = doc.getBoolean("isCustom") ?: local?.isCustom ?: false,
                                usageCount = maxOf((doc.getLong("usageCount") ?: 0L).toInt(), local?.usageCount ?: 0),
                                updatedAtMs = maxOf(remoteUpdated, local?.updatedAtMs ?: 0L),
                            )
                        )
                        deltaProviders++
                    }
                }
            }

            if (allowUpload) {
                for (lp in localProviders.values) {
                    val docId = safeDocId(lp.id, "prov")
                    val shouldUpload = lp.apiKey.isNotBlank() || lp.isCustom || lp.usageCount > 0 ||
                        lp.id == currentPrefs.activeProviderId
                    val remoteDoc = remoteProvMap[docId]
                    val remoteUpdated = remoteDoc?.getLong("updatedAtMs") ?: -1L
                    val remoteKey = remoteDoc?.getString("apiKey").orEmpty()
                    if (shouldUpload && (mode == CloudSyncMode.KEEP_LOCAL_REPLACE_CLOUD || remoteDoc == null || lp.updatedAtMs > remoteUpdated || (remoteKey.isBlank() && lp.apiKey.isNotBlank()))) {
                        val estSize = 240L + lp.apiKey.length
                        if (!isUnlimited && byteBudgetRemaining < estSize) continue
                        if (!isUnlimited) byteBudgetRemaining -= estSize
                        val safeName = lp.name.trim().ifBlank { docId }.take(120)
                        val payload = mapOf(
                            "userId" to uid,
                            "name" to safeName,
                            "badge" to lp.badge,
                            "protocol" to lp.protocol,
                            "baseUrl" to lp.baseUrl,
                            "apiKey" to lp.apiKey,
                            "selectedModel" to lp.selectedModel,
                            "cachedModelsJson" to "[]",
                            "temperature" to lp.temperature.toDouble(),
                            "topP" to lp.topP.toDouble(),
                            "maxTokens" to lp.maxTokens,
                            "requiresKey" to lp.requiresKey,
                            "isCustom" to lp.isCustom,
                            "usageCount" to lp.usageCount,
                            "updatedAtMs" to lp.updatedAtMs,
                            "syncedAt" to FieldValue.serverTimestamp(),
                        )
                        userDoc.collection("providers").document(docId).set(payload, SetOptions.merge()).await()
                        deltaProviders++
                    }
                }
            }

            // 2. Account Profile State
            val allSessions = dao.getAllSessionsOnce()
            val allMessages = dao.getAllMessagesOnce()
            val localTotalTokens = allSessions.sumOf { it.tokenCount }
            val localTotalCost = allMessages.sumOf { it.estimatedCostUsd }

            val accountRef = userDoc.collection("account").document("profile_state")
            val remoteAccount = accountRef.get(Source.SERVER).await()
            val remoteAccountUpdatedMs = remoteAccount.getLong("updatedAtMs") ?: 0L
            val shouldApplyRemotePrefs = mode == CloudSyncMode.KEEP_CLOUD_REPLACE_LOCAL ||
                currentPrefs.prefsUpdatedAtMs == 0L ||
                remoteAccountUpdatedMs > currentPrefs.prefsUpdatedAtMs

            if (allowDownload && remoteAccount.exists() && shouldApplyRemotePrefs) {
                @Suppress("UNCHECKED_CAST")
                val remoteHidden = (remoteAccount.get("hiddenProviderIds") as? List<*>)
                    ?.mapNotNull { it as? String }?.toSet()
                val mergedHidden = if (mode == CloudSyncMode.KEEP_CLOUD_REPLACE_LOCAL) {
                    remoteHidden ?: emptySet()
                } else {
                    currentPrefs.hiddenProviderIds + (remoteHidden ?: emptySet())
                }
                @Suppress("UNCHECKED_CAST")
                val remoteExcluded = (remoteAccount.get("excludedSyncSessionIds") as? List<*>)
                    ?.mapNotNull { it as? String }?.toSet()
                prefsStore.applyCloudSnapshot(
                    activeProviderId = if (mode == CloudSyncMode.KEEP_CLOUD_REPLACE_LOCAL) {
                        remoteAccount.getString("activeProviderId")
                    } else {
                        currentPrefs.activeProviderId.takeIf { it != "preset_pollinations_free" }
                            ?: remoteAccount.getString("activeProviderId")
                    },
                    defaultPersonaId = remoteAccount.getString("defaultPersonaId"),
                    themePresetId = remoteAccount.getString("themePresetId"),
                    customPrimaryHex = remoteAccount.getString("customPrimaryHex"),
                    avatarGender = remoteAccount.getString("avatarGender"),
                    imagineProvider = remoteAccount.getString("imagineProvider"),
                    imagineModel = remoteAccount.getString("imagineModel"),
                    imagineApiKey = currentPrefs.imagineApiKey.ifBlank { remoteAccount.getString("imagineApiKey").orEmpty() },
                    imagineCustomUrl = currentPrefs.imagineCustomUrl.ifBlank { remoteAccount.getString("imagineCustomUrl").orEmpty() },
                    imagineAskEngineInChat = remoteAccount.getBoolean("imagineAskEngineInChat"),
                    kaggleUsername = currentPrefs.kaggleUsername.ifBlank { remoteAccount.getString("kaggleUsername").orEmpty() },
                    kaggleKey = currentPrefs.kaggleKey.ifBlank { remoteAccount.getString("kaggleKey").orEmpty() },
                    kaggleKernelSlug = remoteAccount.getString("kaggleKernelSlug"),
                    kaggleModelId = remoteAccount.getString("kaggleModelId"),
                    soundsEnabled = remoteAccount.getBoolean("soundsEnabled"),
                    animaleseEnabled = remoteAccount.getBoolean("animaleseEnabled"),
                    hapticsEnabled = remoteAccount.getBoolean("hapticsEnabled"),
                    notificationsEnabled = remoteAccount.getBoolean("notificationsEnabled"),
                    starredModelsJson = remoteAccount.getString("starredModelsJson")
                        ?.takeIf { mode == CloudSyncMode.KEEP_CLOUD_REPLACE_LOCAL || currentPrefs.starredModelsJson == "[]" }
                        ?: currentPrefs.starredModelsJson,
                    hiddenProviderIds = mergedHidden,
                    moodMethod = remoteAccount.getString("moodMethod"),
                    typingSoundStyle = remoteAccount.getString("typingSoundStyle"),
                    typingSoundPitch = remoteAccount.getDouble("typingSoundPitch")?.toFloat(),
                    typingSoundCadence = remoteAccount.getString("typingSoundCadence"),
                    typingSpeed = remoteAccount.getString("typingSpeed"),
                    ttsEngine = remoteAccount.getString("ttsEngine"),
                    ttsVoiceName = remoteAccount.getString("ttsVoiceName"),
                    sttEngine = remoteAccount.getString("sttEngine"),
                    sttApiKey = currentPrefs.sttApiKey.ifBlank { remoteAccount.getString("sttApiKey").orEmpty() },
                    sttModel = remoteAccount.getString("sttModel"),
                    arenaProviderA = remoteAccount.getString("arenaProviderA"),
                    arenaModelA = remoteAccount.getString("arenaModelA"),
                    arenaPersonaA = remoteAccount.getString("arenaPersonaA"),
                    arenaProviderB = remoteAccount.getString("arenaProviderB"),
                    arenaModelB = remoteAccount.getString("arenaModelB"),
                    arenaPersonaB = remoteAccount.getString("arenaPersonaB"),
                    maxAutoRetries = remoteAccount.getLong("maxAutoRetries")?.toInt(),
                    codeWordWrap = remoteAccount.getBoolean("codeWordWrap"),
                    mainThemeMode = remoteAccount.getString("mainThemeMode"),
                    normalThemeTone = remoteAccount.getString("normalThemeTone"),
                    assistantAutoAttachScreenshot = remoteAccount.getBoolean("assistantAutoAttachScreenshot"),
                    cloudStorageTier = remoteAccount.getString("cloudStorageTier"),
                    excludedSyncSessionIds = remoteExcluded,
                    remoteUpdatedAtMs = remoteAccountUpdatedMs,
                )
                val remoteLiveEngine = remoteAccount.getString("liveTtsEngine")
                val remoteLiveVoice = remoteAccount.getString("liveTtsVoiceName")
                if (!remoteLiveEngine.isNullOrBlank()) {
                    prefsStore.updateLiveVoiceSettings(
                        engine = remoteLiveEngine,
                        voice = remoteLiveVoice.orEmpty(),
                        pitch = remoteAccount.getDouble("liveTtsPitch")?.toFloat() ?: currentPrefs.liveTtsPitch,
                        rate = remoteAccount.getDouble("liveTtsSpeechRate")?.toFloat() ?: currentPrefs.liveTtsSpeechRate,
                    )
                }
                remoteAccount.getString("startupSoundId")?.takeIf { it.isNotBlank() }?.let { sid ->
                    prefsStore.updateStartupSound(sid)
                }
            }

            if (allowUpload) {
                val uploadUpdatedMs = maxOf(System.currentTimeMillis(), currentPrefs.prefsUpdatedAtMs)
                val accountPayload = mapOf(
                    "userId" to uid,
                    "email" to (user.email ?: ""),
                    "onboardingCompleted" to true,
                    "activeProviderId" to currentPrefs.activeProviderId,
                    "defaultPersonaId" to currentPrefs.defaultPersonaId,
                    "mainThemeMode" to currentPrefs.mainThemeMode,
                    "normalThemeTone" to currentPrefs.normalThemeTone,
                    "themePresetId" to currentPrefs.themePresetId,
                    "customPrimaryHex" to currentPrefs.customPrimaryHex,
                    "avatarGender" to currentPrefs.avatarGender,
                    "assistantAutoAttachScreenshot" to currentPrefs.assistantAutoAttachScreenshot,
                    "cloudStorageTier" to currentPrefs.cloudStorageTier,
                    "excludedSyncSessionIds" to currentPrefs.excludedSyncSessionIds.toList(),
                    "imagineProvider" to currentPrefs.imagineProvider,
                    "imagineModel" to currentPrefs.imagineModel,
                    "imagineApiKey" to currentPrefs.imagineApiKey,
                    "imagineCustomUrl" to currentPrefs.imagineCustomUrl,
                    "imagineAskEngineInChat" to currentPrefs.imagineAskEngineInChat,
                    "kaggleUsername" to currentPrefs.kaggleUsername,
                    "kaggleKey" to currentPrefs.kaggleKey,
                    "kaggleKernelSlug" to currentPrefs.kaggleKernelSlug,
                    "kaggleModelId" to currentPrefs.kaggleModelId,
                    "soundsEnabled" to currentPrefs.soundsEnabled,
                    "animaleseEnabled" to currentPrefs.animaleseEnabled,
                    "hapticsEnabled" to currentPrefs.hapticsEnabled,
                    "notificationsEnabled" to currentPrefs.notificationsEnabled,
                    "starredModelsJson" to currentPrefs.starredModelsJson.take(4096),
                    "hiddenProviderIds" to currentPrefs.hiddenProviderIds.toList(),
                    "moodMethod" to currentPrefs.moodMethod,
                    "typingSoundStyle" to currentPrefs.typingSoundStyle,
                    "typingSoundPitch" to currentPrefs.typingSoundPitch.toDouble(),
                    "typingSoundCadence" to currentPrefs.typingSoundCadence,
                    "typingSpeed" to currentPrefs.typingSpeed,
                    "ttsEngine" to currentPrefs.ttsEngine,
                    "ttsVoiceName" to currentPrefs.ttsVoiceName,
                    "liveTtsEngine" to currentPrefs.liveTtsEngine,
                    "liveTtsVoiceName" to currentPrefs.liveTtsVoiceName,
                    "liveTtsPitch" to currentPrefs.liveTtsPitch.toDouble(),
                    "liveTtsSpeechRate" to currentPrefs.liveTtsSpeechRate.toDouble(),
                    "startupSoundId" to currentPrefs.startupSoundId,
                    "sttEngine" to currentPrefs.sttEngine,
                    "sttApiKey" to currentPrefs.sttApiKey,
                    "sttModel" to currentPrefs.sttModel,
                    "arenaProviderA" to currentPrefs.arenaProviderA,
                    "arenaModelA" to currentPrefs.arenaModelA,
                    "arenaPersonaA" to currentPrefs.arenaPersonaA,
                    "arenaProviderB" to currentPrefs.arenaProviderB,
                    "arenaModelB" to currentPrefs.arenaModelB,
                    "arenaPersonaB" to currentPrefs.arenaPersonaB,
                    "maxAutoRetries" to currentPrefs.maxAutoRetries,
                    "codeWordWrap" to currentPrefs.codeWordWrap,
                    "totalSessions" to maxOf(allSessions.size.toLong(), remoteAccount.getLong("totalSessions") ?: 0L),
                    "totalMessages" to maxOf(allMessages.size.toLong(), remoteAccount.getLong("totalMessages") ?: 0L),
                    "totalTokens" to maxOf(localTotalTokens, remoteAccount.getLong("totalTokens") ?: 0L),
                    "totalEstimatedCostUsd" to maxOf(localTotalCost, remoteAccount.getDouble("totalEstimatedCostUsd") ?: 0.0),
                    "updatedAtMs" to uploadUpdatedMs,
                    "syncedAt" to FieldValue.serverTimestamp(),
                )
                accountRef.set(accountPayload, SetOptions.merge()).await()
                if (!isUnlimited) byteBudgetRemaining = (byteBudgetRemaining - 1536L).coerceAtLeast(0L)
            }

            // 3. Custom Personas
            val builtInPersonaIds = setOf("default", "celysia", "celeste", "coder", "researcher", "writer", "coach", "anime", "roaster")
            var deltaPersonas = 0
            val localPersonas = dao.getAllPersonasOnce().associateBy { it.id }
            val remotePersonasSnap = userDoc.collection("personas").get(Source.SERVER).await()
            val remotePersonaIds = remotePersonasSnap.documents.map { it.id }.toSet()
            if (allowDownload) {
                for (doc in remotePersonasSnap.documents) {
                    if (mode == CloudSyncMode.KEEP_CLOUD_REPLACE_LOCAL || doc.id !in localPersonas) {
                        dao.upsertPersona(
                            CustomPersonaEntity(
                                id = doc.id,
                                name = doc.getString("name").orEmpty().ifBlank { "Persona" },
                                iconKey = doc.getString("iconKey") ?: doc.getString("emoji") ?: "sparkle",
                                tagline = doc.getString("tagline").orEmpty(),
                                systemPrompt = doc.getString("systemPrompt").orEmpty(),
                                accentHex = doc.getString("accentHex") ?: "#A855F7",
                                createdAtMs = doc.getLong("createdAtMs") ?: System.currentTimeMillis(),
                            )
                        )
                        deltaPersonas++
                    }
                }
            }
            if (allowUpload) {
                for (lp in localPersonas.values) {
                    if (lp.id in builtInPersonaIds) continue
                    val docId = safeDocId(lp.id, "persona")
                    if (mode == CloudSyncMode.KEEP_LOCAL_REPLACE_CLOUD || docId !in remotePersonaIds) {
                        val est = 220L + lp.systemPrompt.take(2000).length
                        if (!isUnlimited && byteBudgetRemaining < est + 12_000L) break
                        if (!isUnlimited) byteBudgetRemaining -= est
                        userDoc.collection("personas").document(docId).set(
                            mapOf(
                                "userId" to uid,
                                "name" to lp.name.trim().ifBlank { "Custom Persona" }.take(80),
                                "iconKey" to lp.iconKey.ifBlank { "sparkle" },
                                "tagline" to lp.tagline.take(200),
                                "systemPrompt" to lp.systemPrompt.take(2000),
                                "accentHex" to lp.accentHex.ifBlank { "#A855F7" },
                                "createdAtMs" to lp.createdAtMs,
                            ),
                            SetOptions.merge(),
                        ).await()
                        deltaPersonas++
                    }
                }
            }

            // 4. Memories
            var deltaMemories = 0
            val localMemories = dao.getAllMemoriesOnce().associateBy { it.id }
            val remoteMemoriesSnap = userDoc.collection("memories").get(Source.SERVER).await()
            val remoteMemoryIds = remoteMemoriesSnap.documents.map { it.id }.toSet()
            if (allowDownload) {
                for (doc in remoteMemoriesSnap.documents) {
                    if (mode == CloudSyncMode.KEEP_CLOUD_REPLACE_LOCAL || doc.id !in localMemories) {
                        dao.upsertMemory(
                            MemoryEntity(
                                id = doc.id,
                                title = doc.getString("title").orEmpty().ifBlank { "Memory" },
                                content = doc.getString("content").orEmpty(),
                                enabled = doc.getBoolean("enabled") ?: true,
                                createdAtMs = doc.getLong("createdAtMs") ?: System.currentTimeMillis(),
                            )
                        )
                        deltaMemories++
                    }
                }
            }
            if (allowUpload) {
                for (lm in localMemories.values) {
                    val docId = safeDocId(lm.id, "mem")
                    if (mode == CloudSyncMode.KEEP_LOCAL_REPLACE_CLOUD || docId !in remoteMemoryIds) {
                        val est = 180L + lm.content.take(2000).length
                        if (!isUnlimited && byteBudgetRemaining < est) break
                        if (!isUnlimited) byteBudgetRemaining -= est
                        userDoc.collection("memories").document(docId).set(
                            mapOf(
                                "userId" to uid,
                                "title" to lm.title.trim().ifBlank { "Memory" }.take(120),
                                "content" to lm.content.take(2000),
                                "enabled" to lm.enabled,
                                "createdAtMs" to lm.createdAtMs,
                            ),
                            SetOptions.merge(),
                        ).await()
                        deltaMemories++
                    }
                }
            }

            // 5. Slash Prompt Templates
            var deltaTemplates = 0
            val localTemplates = dao.getAllPromptTemplatesOnce().associateBy { it.id }
            val remoteTemplatesSnap = userDoc.collection("templates").get(Source.SERVER).await()
            val remoteTemplateIds = remoteTemplatesSnap.documents.map { it.id }.toSet()
            if (allowDownload) {
                for (doc in remoteTemplatesSnap.documents) {
                    if (mode == CloudSyncMode.KEEP_CLOUD_REPLACE_LOCAL || doc.id !in localTemplates) {
                        dao.upsertPromptTemplate(
                            PromptTemplateEntity(
                                id = doc.id,
                                slashKey = doc.getString("slashKey") ?: "/custom",
                                title = doc.getString("title") ?: "Template",
                                promptBody = doc.getString("promptBody").orEmpty(),
                                createdAtMs = doc.getLong("createdAtMs") ?: System.currentTimeMillis(),
                            )
                        )
                        deltaTemplates++
                    }
                }
            }
            if (allowUpload) {
                for (lt in localTemplates.values) {
                    val docId = safeDocId(lt.id, "tpl")
                    if (mode == CloudSyncMode.KEEP_LOCAL_REPLACE_CLOUD || docId !in remoteTemplateIds) {
                        val est = 180L + lt.promptBody.take(2000).length
                        if (!isUnlimited && byteBudgetRemaining < est) break
                        if (!isUnlimited) byteBudgetRemaining -= est
                        userDoc.collection("templates").document(docId).set(
                            mapOf(
                                "userId" to uid,
                                "slashKey" to lt.slashKey.trim().ifBlank { "/custom" },
                                "title" to lt.title.trim().ifBlank { "Template" },
                                "promptBody" to lt.promptBody.take(2000),
                                "createdAtMs" to lt.createdAtMs,
                            ),
                            SetOptions.merge(),
                        ).await()
                        deltaTemplates++
                    }
                }
            }

            // 6. Compressed ZIP Chat Archive Download & Legacy Migration
            var downloaded = 0
            var uploaded = 0
            var rawUncompressedBytes = 0L
            var quotaExceeded = false
            val oversizedChats = mutableListOf<CloudStorageItem>()

            if (allowDownload) {
                val localSessionsById = dao.getAllSessionsOnce().associateBy { it.id }
                // 6a. Unzip and restore from new compressed archive bundle
                val (remoteBundle, _, _) = readRemoteArchiveBundle(userDoc)
                if (remoteBundle != null) {
                    for (rs in remoteBundle.sessions) {
                        val local = localSessionsById[rs.id]
                        val localMsgIds = dao.getMessagesForSessionOnce(rs.id).map { it.id }.toSet()
                        val hasMissing = rs.messages.any { it.id !in localMsgIds }
                        if (mode == CloudSyncMode.KEEP_CLOUD_REPLACE_LOCAL || local == null || rs.updatedAtMs > local.updatedAtMs || hasMissing) {
                            dao.upsertSession(
                                SessionEntity(
                                    id = rs.id,
                                    title = rs.title.ifBlank { "Chat" },
                                    personaId = rs.personaId,
                                    providerId = rs.providerId,
                                    modelName = rs.modelName,
                                    pinned = rs.pinned,
                                    archived = rs.archived,
                                    isLocked = local?.isLocked ?: false,
                                    isArena = rs.isArena,
                                    arenaProviderA = rs.arenaProviderA,
                                    arenaModelA = rs.arenaModelA,
                                    arenaPersonaA = rs.arenaPersonaA,
                                    arenaProviderB = rs.arenaProviderB,
                                    arenaModelB = rs.arenaModelB,
                                    arenaPersonaB = rs.arenaPersonaB,
                                    arenaParticipantsJson = rs.arenaParticipantsJson,
                                    activeLeafId = rs.activeLeafId,
                                    messageCount = maxOf(rs.messageCount, rs.messages.size),
                                    tokenCount = rs.tokenCount,
                                    lastMessagePreview = rs.lastMessagePreview,
                                    createdAtMs = rs.createdAtMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                                    updatedAtMs = rs.updatedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                                )
                            )
                            for (rm in rs.messages) {
                                if (rm.id !in localMsgIds) {
                                    dao.upsertMessage(
                                        MessageEntity(
                                            id = rm.id,
                                            sessionId = rs.id,
                                            parentId = rm.parentId,
                                            role = rm.role,
                                            speakerLabel = rm.speakerLabel,
                                            content = rm.content,
                                            thought = rm.thought,
                                            preToolContent = rm.preToolContent,
                                            toolPillsJson = rm.toolPillsJson,
                                            mood = rm.mood,
                                            providerName = rm.providerName,
                                            modelName = rm.modelName,
                                            tokenEstimate = rm.tokenEstimate,
                                            latencyMs = rm.latencyMs,
                                            tokensPerSec = rm.tokensPerSec,
                                            estimatedCostUsd = rm.estimatedCostUsd,
                                            isCompactSummary = rm.isCompactSummary,
                                            createdAtMs = rm.createdAtMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                                        )
                                    )
                                }
                            }
                            downloaded++
                        }
                    }
                }

                // 6b. Backward-compatible read of any legacy uncompressed sessions
                val legacySnap = runCatching { userDoc.collection("sessions").get(Source.SERVER).await() }.getOrNull()
                if (legacySnap != null && !legacySnap.isEmpty) {
                    val refreshedLocal = dao.getAllSessionsOnce().associateBy { it.id }
                    for (doc in legacySnap.documents) {
                        val sid = doc.id
                        val remoteUpdated = doc.getLong("updatedAtMs") ?: 0L
                        val local = refreshedLocal[sid]
                        val remoteMsgs = userDoc.collection("sessions").document(sid).collection("messages").get(Source.SERVER).await()
                        val localMsgIds = dao.getMessagesForSessionOnce(sid).map { it.id }.toSet()
                        val hasMissingMsgs = remoteMsgs.documents.any { it.id !in localMsgIds }
                        if (mode == CloudSyncMode.KEEP_CLOUD_REPLACE_LOCAL || local == null || remoteUpdated > local.updatedAtMs || hasMissingMsgs) {
                            dao.upsertSession(
                                SessionEntity(
                                    id = sid,
                                    title = doc.getString("title").orEmpty().ifBlank { "Chat" },
                                    personaId = doc.getString("personaId") ?: "default",
                                    providerId = doc.getString("providerId") ?: "preset_pollinations_free",
                                    modelName = doc.getString("modelName").orEmpty(),
                                    pinned = doc.getBoolean("pinned") ?: false,
                                    archived = doc.getBoolean("archived") ?: false,
                                    isLocked = local?.isLocked ?: false,
                                    isArena = doc.getBoolean("isArena") ?: false,
                                    arenaProviderA = doc.getString("arenaProviderA") ?: local?.arenaProviderA ?: "preset_pollinations_free",
                                    arenaModelA = doc.getString("arenaModelA") ?: local?.arenaModelA ?: "openai-fast",
                                    arenaPersonaA = doc.getString("arenaPersonaA") ?: local?.arenaPersonaA ?: "default",
                                    arenaProviderB = doc.getString("arenaProviderB") ?: local?.arenaProviderB ?: "preset_pollinations_free",
                                    arenaModelB = doc.getString("arenaModelB") ?: local?.arenaModelB ?: "openai-fast",
                                    arenaPersonaB = doc.getString("arenaPersonaB") ?: local?.arenaPersonaB ?: "celeste",
                                    arenaParticipantsJson = doc.getString("arenaParticipantsJson") ?: local?.arenaParticipantsJson ?: "",
                                    activeLeafId = doc.getString("activeLeafId").orEmpty(),
                                    messageCount = maxOf((doc.getLong("messageCount") ?: 0L).toInt(), remoteMsgs.size()),
                                    tokenCount = doc.getLong("tokenCount") ?: 0L,
                                    lastMessagePreview = doc.getString("lastMessagePreview").orEmpty(),
                                    createdAtMs = doc.getLong("createdAtMs") ?: System.currentTimeMillis(),
                                    updatedAtMs = remoteUpdated.takeIf { it > 0L } ?: System.currentTimeMillis(),
                                )
                            )
                            for (mdoc in remoteMsgs.documents) {
                                if (mdoc.id !in localMsgIds) {
                                    dao.upsertMessage(
                                        MessageEntity(
                                            id = mdoc.id,
                                            sessionId = sid,
                                            parentId = mdoc.getString("parentId"),
                                            role = mdoc.getString("role") ?: "assistant",
                                            speakerLabel = mdoc.getString("speakerLabel").orEmpty(),
                                            content = mdoc.getString("content").orEmpty(),
                                            thought = mdoc.getString("thought").orEmpty(),
                                            preToolContent = mdoc.getString("preToolContent").orEmpty(),
                                            toolPillsJson = mdoc.getString("toolPillsJson").orEmpty(),
                                            mood = mdoc.getString("mood") ?: "idle",
                                            providerName = mdoc.getString("providerName").orEmpty(),
                                            modelName = mdoc.getString("modelName").orEmpty(),
                                            tokenEstimate = mdoc.getLong("tokenEstimate") ?: 0L,
                                            latencyMs = mdoc.getLong("latencyMs") ?: 0L,
                                            tokensPerSec = (mdoc.getDouble("tokensPerSec") ?: 0.0).toFloat(),
                                            estimatedCostUsd = mdoc.getDouble("estimatedCostUsd") ?: 0.0,
                                            isCompactSummary = mdoc.getBoolean("isCompactSummary") ?: false,
                                            createdAtMs = mdoc.getLong("createdAtMs") ?: System.currentTimeMillis(),
                                        )
                                    )
                                }
                            }
                            downloaded++
                        }
                    }
                }
            }

            // 7. Compress & Upload Chats into Deflate-9 ZIP Archive Chunks
            if (allowUpload) {
                val refreshedSessions = dao.getAllSessionsOnce()
                    .filter { !it.isLocked && it.id !in currentPrefs.excludedSyncSessionIds }
                    .sortedByDescending { it.updatedAtMs }

                val packedSessions = mutableListOf<ArchivedSessionPayload>()
                for (ls in refreshedSessions) {
                    val msgs = dao.getMessagesForSessionOnce(ls.id)
                    if (msgs.isEmpty()) continue
                    packedSessions.add(
                        ArchivedSessionPayload(
                            id = ls.id,
                            title = ls.title.trim().ifBlank { "Untitled Chat" }.take(140),
                            personaId = ls.personaId,
                            providerId = ls.providerId,
                            modelName = ls.modelName,
                            pinned = ls.pinned,
                            archived = ls.archived,
                            isArena = ls.isArena,
                            arenaProviderA = ls.arenaProviderA,
                            arenaModelA = ls.arenaModelA,
                            arenaPersonaA = ls.arenaPersonaA,
                            arenaProviderB = ls.arenaProviderB,
                            arenaModelB = ls.arenaModelB,
                            arenaPersonaB = ls.arenaPersonaB,
                            arenaParticipantsJson = ls.arenaParticipantsJson,
                            activeLeafId = ls.activeLeafId,
                            messageCount = msgs.size,
                            tokenCount = ls.tokenCount,
                            lastMessagePreview = ls.lastMessagePreview.take(180),
                            createdAtMs = ls.createdAtMs,
                            updatedAtMs = ls.updatedAtMs,
                            messages = msgs.map { m ->
                                ArchivedMessagePayload(
                                    id = m.id,
                                    sessionId = ls.id,
                                    parentId = m.parentId,
                                    role = m.role,
                                    speakerLabel = m.speakerLabel,
                                    content = m.content,
                                    thought = m.thought,
                                    preToolContent = m.preToolContent,
                                    toolPillsJson = m.toolPillsJson,
                                    mood = m.mood,
                                    providerName = m.providerName,
                                    modelName = m.modelName,
                                    tokenEstimate = m.tokenEstimate,
                                    latencyMs = m.latencyMs,
                                    tokensPerSec = m.tokensPerSec,
                                    estimatedCostUsd = m.estimatedCostUsd,
                                    isCompactSummary = m.isCompactSummary,
                                    createdAtMs = m.createdAtMs,
                                )
                            },
                        )
                    )
                }

                // Measure full compressed archive first
                val fullBundle = ChatArchiveBundle(version = 1, createdAtMs = System.currentTimeMillis(), sessions = packedSessions)
                val fullRawJson = json.encodeToString(fullBundle)
                rawUncompressedBytes = fullRawJson.toByteArray(Charsets.UTF_8).size.toLong()
                val fullZipBytes = if (packedSessions.isEmpty()) ByteArray(0) else zipJsonToTempBytes(fullRawJson)

                if (isUnlimited || fullZipBytes.size.toLong() <= byteBudgetRemaining) {
                    uploadCompressedArchive(uid, userDoc, packedSessions)
                    uploaded = packedSessions.size
                    // Clean up legacy uncompressed `sessions` collection now that ZIP archive succeeded!
                    deleteLegacySessionsCollection(userDoc)
                } else {
                    // Compressed payload STILL exceeds user quota -> pack what fits & flag oversized chats so user can delete or toggle "Don't Sync"!
                    quotaExceeded = true
                    val fitting = mutableListOf<ArchivedSessionPayload>()
                    for (s in packedSessions) {
                        val candidate = fitting + s
                        val candJson = json.encodeToString(ChatArchiveBundle(version = 1, sessions = candidate))
                        val candZip = zipJsonToTempBytes(candJson)
                        if (candZip.size.toLong() <= byteBudgetRemaining) {
                            fitting.add(s)
                        } else {
                            oversizedChats.add(
                                CloudStorageItem(
                                    collection = "archive_session",
                                    docId = s.id,
                                    title = s.title,
                                    subtitle = "${s.messages.size} msgs · exceeded quota",
                                    sizeBytes = estimateSingleSessionCompressedBytes(s),
                                    isExcludedFromSync = false,
                                )
                            )
                        }
                    }
                    // Also include biggest fitting chats so user can choose which to exclude/delete
                    if (fitting.isNotEmpty()) {
                        uploadCompressedArchive(uid, userDoc, fitting)
                        uploaded = fitting.size
                        deleteLegacySessionsCollection(userDoc)
                    }
                    if (oversizedChats.isEmpty()) {
                        packedSessions.take(8).forEach { s ->
                            oversizedChats.add(
                                CloudStorageItem(
                                    collection = "archive_session",
                                    docId = s.id,
                                    title = s.title,
                                    subtitle = "${s.messages.size} msgs",
                                    sizeBytes = estimateSingleSessionCompressedBytes(s),
                                    isExcludedFromSync = false,
                                )
                            )
                        }
                    }
                }
            }

            val inspected = inspectCloudStorage(currentPrefs).getOrNull()
            val totalCloudBytes = inspected?.usedBytes ?: 0L
            val totalCloudChats = inspected?.items?.count { it.collection == "archive_session" || it.collection == "sessions" } ?: uploaded
            val totalCloudProviders = inspected?.items?.count { it.collection == "providers" } ?: maxOf(remoteProvMap.size, deltaProviders)
            val totalCloudPersonas = inspected?.items?.count { it.collection == "personas" } ?: maxOf(remotePersonaIds.size, deltaPersonas)
            val totalCloudMemories = inspected?.items?.count { it.collection == "memories" } ?: maxOf(remoteMemoryIds.size, deltaMemories)

            val usedKb = "%.1f".format(totalCloudBytes / 1024.0)
            val rawKb = "%.1f".format(maxOf(rawUncompressedBytes, inspected?.rawBytes ?: 0L) / 1024.0)
            val quotaText = if (isUnlimited) "No Limit" else "${"%.1f".format(quotaBytes / 1024.0)} KB ($tierLabel)"
            val summary = if (quotaExceeded) {
                "Compressed Sync full ($usedKb / $quotaText, raw $rawKb KB). ${oversizedChats.size} chat(s) need exclusion or deletion."
            } else {
                "ZIP Cloud Synced ($usedKb / $quotaText · raw $rawKb KB): $totalCloudChats chats (↑$uploaded ↓$downloaded) · $totalCloudProviders providers · $totalCloudPersonas personas · $totalCloudMemories memories"
            }
            DevLogBuffer.add("INFO", "CloudSync", summary)
            SyncReport(
                uploadedSessions = uploaded,
                downloadedSessions = downloaded,
                syncedProviders = totalCloudProviders,
                syncedPersonas = totalCloudPersonas,
                syncedMemories = totalCloudMemories,
                syncedTemplates = deltaTemplates,
                usedBytes = totalCloudBytes,
                quotaBytes = quotaBytes,
                rawUncompressedBytes = maxOf(rawUncompressedBytes, inspected?.rawBytes ?: 0L),
                isUnlimited = isUnlimited,
                quotaExceeded = quotaExceeded,
                oversizedChats = oversizedChats,
                message = summary,
                storageSummary = inspected,
            )
        }.onFailure { err ->
            val detail = err.localizedMessage ?: err.javaClass.simpleName
            DevLogBuffer.add("ERROR", "CloudSync", "Sync failed (db=${databaseId.ifBlank { "(default)" }}): $detail")
        }
    }
}
