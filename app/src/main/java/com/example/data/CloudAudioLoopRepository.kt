package com.example.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import androidx.annotation.Keep
import androidx.core.content.FileProvider
import com.example.R
import com.example.mqtt.AudioLoopRetentionPolicy
import com.example.mqtt.ImaAdpcmCodec
import com.example.system.AudioClipRecorder
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Keep
@IgnoreExtraProperties
data class AudioLoopClipDocument(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deviceLabel: String = "",
    val source: String = "LIVE_STREAM",
    val codec: String = "IMA_ADPCM_8K",
    val sampleRateHz: Long = 8000L,
    val durationSec: Long = 0L,
    val byteSize: Long = 0L,
    val retentionHours: Long = 24L,
    val audioBase64: String = "",
    val recordedAtMs: Long = 0L,
    val expiresAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

/**
 * Firestore repository for user-scoped rolling audio loop clips synced under
 * /users/{uid}/audioLoops/{clipId} with automatic 24h / 7d expiry deletion.
 */
class CloudAudioLoopRepository private constructor(
    private val dbProvider: () -> FirebaseFirestore?
) {

    constructor(db: FirebaseFirestore) : this({ db })

    constructor(context: Context) : this({
        runCatching {
            FirebaseFirestore.getInstance(
                context.applicationContext.getString(R.string.firestore_database_id)
            )
        }.getOrNull()
    })

    private fun authOrNull() = runCatching { Firebase.auth }.getOrNull()

    private fun dbOrThrow(): FirebaseFirestore {
        return dbProvider()
            ?: throw IllegalStateException("Firebase is not configured in this build.")
    }

    private fun requireUserId(): String {
        return authOrNull()?.currentUser?.uid
            ?: throw IllegalStateException("Sign in with Google to sync audio loop clips.")
    }

    fun observeClips(uid: String): Flow<List<AudioLoopClipDocument>> = flow {
        val auth = authOrNull()
        val db = dbProvider()
        if (auth == null || db == null) {
            emit(emptyList())
            return@flow
        }
        require(uid.isNotBlank() && auth.currentUser?.uid == uid) {
            "Audio Loop listener requires an authenticated Google user."
        }
        val path = "users/$uid/$COLLECTION"
        emitAll(
            db.collection("users").document(uid)
                .collection(COLLECTION)
                .orderBy("recordedAtMs", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(
                            AudioLoopClipDocument::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && authOrNull()?.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun uploadSegment(
        deviceLabel: String,
        source: String,
        encodedAdpcm: ByteArray,
        sampleRateHz: Int,
        durationSec: Int,
        recordedAtMs: Long,
        retentionHours: Int
    ): Result<String> {
        var docPath = "users/${authOrNull()?.currentUser?.uid ?: "unauthenticated"}/$COLLECTION"
        return try {
            val db = dbOrThrow()
            val uid = requireUserId()
            require(encodedAdpcm.size in 16..500_000) {
                "Audio segment size (${encodedAdpcm.size} bytes) is outside allowed bounds."
            }
            val safeSource = if (source == "MIC_LOOP") "MIC_LOOP" else "LIVE_STREAM"
            val safeRate = sampleRateHz.coerceIn(8000, 16000)
            val safeDuration = durationSec.coerceIn(1, 120)
            val safeRetention = if (retentionHours >= AudioLoopRetentionPolicy.RETENTION_7D) {
                AudioLoopRetentionPolicy.RETENTION_7D
            } else {
                AudioLoopRetentionPolicy.RETENTION_24H
            }
            val safeLabel = deviceLabel.trim().take(64).ifBlank { "PulseLink Device" }
            val safeRecorded = if (recordedAtMs > 0L) recordedAtMs else System.currentTimeMillis()
            val expiresAtMs = AudioLoopRetentionPolicy.expiresAtMs(safeRecorded, safeRetention)
            val base64Audio = Base64.encodeToString(encodedAdpcm, Base64.NO_WRAP)
            require(base64Audio.length in 16..700_000) {
                "Encoded audio payload exceeds document limit."
            }

            val clipId = "loop_${safeRecorded}_${UUID.randomUUID().toString().take(8)}"
            val docRef = db.collection("users").document(uid)
                .collection(COLLECTION).document(clipId)
            docPath = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "deviceLabel" to safeLabel,
                "source" to safeSource,
                "codec" to CODEC_IMA_ADPCM_8K,
                "sampleRateHz" to safeRate,
                "durationSec" to safeDuration,
                "byteSize" to encodedAdpcm.size,
                "retentionHours" to safeRetention,
                "audioBase64" to base64Audio,
                "recordedAtMs" to safeRecorded,
                "expiresAtMs" to expiresAtMs,
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(clipId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteClip(clipId: String): Result<Unit> {
        var docPath = "users/${authOrNull()?.currentUser?.uid ?: "unauthenticated"}/$COLLECTION/$clipId"
        return try {
            val db = dbOrThrow()
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection(COLLECTION).document(clipId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun purgeExpiredAndOverflow(
        retentionHours: Int,
        maxClips: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Result<Int> {
        var colPath = "users/${authOrNull()?.currentUser?.uid ?: "unauthenticated"}/$COLLECTION"
        return try {
            val db = dbOrThrow()
            val uid = requireUserId()
            val colRef = db.collection("users").document(uid).collection(COLLECTION)
            colPath = colRef.path
            val snap = colRef.get().await()
            val metas = snap.documents.map { doc ->
                val recorded = (doc.data?.get("recordedAtMs") as? Number)?.toLong() ?: 0L
                val expires = (doc.data?.get("expiresAtMs") as? Number)?.toLong() ?: 0L
                AudioLoopRetentionPolicy.ClipMeta(
                    id = doc.id,
                    recordedAtMs = recorded,
                    expiresAtMs = expires
                )
            }
            val toDelete = AudioLoopRetentionPolicy.findExpiredOrOverflowIds(
                clips = metas,
                retentionHours = retentionHours,
                maxClips = maxClips,
                nowMs = nowMs
            )
            var deleted = 0
            for (id in toDelete) {
                colRef.document(id).delete().await()
                deleted++
            }
            Result.success(deleted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, colPath)
            Result.failure(e)
        }
    }

    suspend fun deleteAllClips(): Result<Int> {
        var colPath = "users/${authOrNull()?.currentUser?.uid ?: "unauthenticated"}/$COLLECTION"
        return try {
            val db = dbOrThrow()
            val uid = requireUserId()
            val colRef = db.collection("users").document(uid).collection(COLLECTION)
            colPath = colRef.path
            val snap = colRef.get().await()
            var deleted = 0
            for (doc in snap.documents) {
                doc.reference.delete().await()
                deleted++
            }
            Result.success(deleted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, colPath)
            Result.failure(e)
        }
    }

    companion object {
        const val COLLECTION = "audioLoops"
        const val CODEC_IMA_ADPCM_8K = "IMA_ADPCM_8K"

        fun decodeToWavBytes(clip: AudioLoopClipDocument): ByteArray {
            val adpcmBytes = Base64.decode(clip.audioBase64, Base64.DEFAULT)
            val samples = ImaAdpcmCodec.decode(adpcmBytes)
            val pcmBytes = ImaAdpcmCodec.shortsToPcmBytes(samples)
            val rate = clip.sampleRateHz.toInt().coerceIn(8000, 16000)
            val header = AudioClipRecorder.buildWavHeader(
                dataSizeBytes = pcmBytes.size,
                sampleRateHz = rate,
                channels = 1,
                bitsPerSample = 16
            )
            return header + pcmBytes
        }

        fun saveClipToDownloads(context: Context, clip: AudioLoopClipDocument): Result<String> {
            return runCatching {
                val wavBytes = decodeToWavBytes(clip)
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(
                    Date(if (clip.recordedAtMs > 0L) clip.recordedAtMs else System.currentTimeMillis())
                )
                val fileName = "PulseLink_Loop_$stamp.wav"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PulseLink")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("Unable to create audio file in Downloads")
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(wavBytes)
                    } ?: error("Unable to write audio clip")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "Saved Downloads/PulseLink/$fileName"
                } else {
                    val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "PulseLink")
                    dir.mkdirs()
                    val outFile = File(dir, fileName)
                    FileOutputStream(outFile).use { out -> out.write(wavBytes) }
                    "Saved ${outFile.name}"
                }
            }
        }

        fun createShareableWavUri(context: Context, clip: AudioLoopClipDocument): Result<Uri> {
            return runCatching {
                val wavBytes = decodeToWavBytes(clip)
                val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
                // Clean up stale shared loop WAVs older than 24h so local cache stays tiny
                val staleCutoff = System.currentTimeMillis() - 86_400_000L
                exportDir.listFiles()?.forEach { f ->
                    if (f.name.startsWith("loop_share_") && f.lastModified() < staleCutoff) {
                        runCatching { f.delete() }
                    }
                }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(
                    Date(if (clip.recordedAtMs > 0L) clip.recordedAtMs else System.currentTimeMillis())
                )
                val outFile = File(exportDir, "loop_share_$stamp.wav")
                FileOutputStream(outFile).use { out -> out.write(wavBytes) }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            }
        }
    }
}
