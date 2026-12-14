package com.example.data

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

@Keep
@IgnoreExtraProperties
data class VaultSnapshotDocument(
    @DocumentId val id: String = "",
    val userId: String = "",
    val encryptedEnvelope: String = "",
    val deviceCount: Long = 0L,
    val macroCount: Long = 0L,
    val ruleCount: Long = 0L,
    val updatedLabel: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("hasEmail", !provider.email.isNullOrBlank())
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("hasEmail", !currentUser?.email.isNullOrBlank())
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

class CloudVaultRepository private constructor(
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
            ?: throw IllegalStateException("Sign in with Google before accessing Cloud Vault.")
    }

    fun observeDefaultVault(uid: String): Flow<VaultSnapshotDocument?> = flow {
        val auth = authOrNull()
        val db = dbProvider()
        if (auth == null || db == null) {
            emit(null)
            return@flow
        }
        require(uid.isNotBlank() && auth.currentUser?.uid == uid) {
            "Cloud Vault listener requires an authenticated Google user."
        }
        val path = "users/$uid/vault/$DEFAULT_VAULT_ID"
        emitAll(
            db.collection("users").document(uid).collection("vault").document(DEFAULT_VAULT_ID)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        VaultSnapshotDocument::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && authOrNull()?.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveDefaultVault(
        encryptedEnvelope: String,
        deviceCount: Int,
        macroCount: Int,
        ruleCount: Int,
        updatedLabel: String
    ): Result<Unit> {
        var docPath = "users/${authOrNull()?.currentUser?.uid ?: "unauthenticated"}/vault/$DEFAULT_VAULT_ID"
        return try {
            val db = dbOrThrow()
            val uid = requireUserId()
            val trimmedEnv = encryptedEnvelope.trim()
            require(trimmedEnv.length in 16..262_144) {
                "Encrypted vault envelope size is out of bounds."
            }
            val safeDevices = deviceCount.coerceIn(0, 25).toLong()
            val safeMacros = macroCount.coerceIn(0, 30).toLong()
            val safeRules = ruleCount.coerceIn(0, 20).toLong()
            val safeLabel = updatedLabel.trim().take(120).ifBlank { "Encrypted Vault" }

            val docRef = db.collection("users").document(uid)
                .collection("vault").document(DEFAULT_VAULT_ID)
            docPath = docRef.path

            val exists = docRef.get().await().exists()
            if (exists) {
                docRef.update(
                    mapOf(
                        "encryptedEnvelope" to trimmedEnv,
                        "deviceCount" to safeDevices,
                        "macroCount" to safeMacros,
                        "ruleCount" to safeRules,
                        "updatedLabel" to safeLabel,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "encryptedEnvelope" to trimmedEnv,
                        "deviceCount" to safeDevices,
                        "macroCount" to safeMacros,
                        "ruleCount" to safeRules,
                        "updatedLabel" to safeLabel,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun fetchDefaultVault(): Result<VaultSnapshotDocument?> {
        var docPath = "users/${authOrNull()?.currentUser?.uid ?: "unauthenticated"}/vault/$DEFAULT_VAULT_ID"
        return try {
            val db = dbOrThrow()
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("vault").document(DEFAULT_VAULT_ID)
            docPath = docRef.path
            val snap = docRef.get().await()
            val doc = if (!snap.exists()) null else snap.toObject(
                VaultSnapshotDocument::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            Result.success(doc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteDefaultVault(): Result<Unit> {
        var docPath = "users/${authOrNull()?.currentUser?.uid ?: "unauthenticated"}/vault/$DEFAULT_VAULT_ID"
        return try {
            val db = dbOrThrow()
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("vault").document(DEFAULT_VAULT_ID)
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

    companion object {
        const val DEFAULT_VAULT_ID = "default"
    }
}
