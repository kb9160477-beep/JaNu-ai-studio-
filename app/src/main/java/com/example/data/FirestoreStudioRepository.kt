package com.example.data

import android.content.Context
import com.example.R
import com.example.model.ApiUsageLog
import com.example.model.CreationItem
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FirestoreStudioRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun todayDateKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    suspend fun ensureUserProfile(preferredLanguageCode: String): Result<UserProfile> {
        val uid = auth.currentUser?.uid
        val path = "users/${uid ?: "unauthenticated"}"
        return try {
            val activeUid = requireUserId()
            val user = auth.currentUser
            val docRef = db.collection("users").document(activeUid)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                val today = todayDateKey()
                val displayName = user?.displayName?.take(80).orEmpty().ifBlank { "Studio Creator" }
                val email = user?.email?.take(120).orEmpty()
                val lang = if (preferredLanguageCode == "ur") "ur" else "en"
                val payload = mapOf(
                    "userId" to activeUid,
                    "displayName" to displayName,
                    "email" to email,
                    "preferredLanguage" to lang,
                    "dailyLimit" to 25L,
                    "generationsToday" to 0L,
                    "lastUsageDate" to today,
                    "role" to "user",
                    "blocked" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
                val created = docRef.get().await()
                    .toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: UserProfile(
                        id = activeUid,
                        userId = activeUid,
                        displayName = displayName,
                        email = email,
                        preferredLanguage = lang,
                        dailyLimit = 25L,
                        generationsToday = 0L,
                        lastUsageDate = today,
                        role = "user",
                        blocked = false
                    )
                Result.success(created)
            } else {
                val profile = snapshot.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: UserProfile(id = activeUid, userId = activeUid)

                val today = todayDateKey()
                if (profile.lastUsageDate != today) {
                    docRef.update(
                        mapOf(
                            "generationsToday" to 0L,
                            "lastUsageDate" to today,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    Result.success(profile.copy(generationsToday = 0L, lastUsageDate = today))
                } else {
                    Result.success(profile)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        require(uid == userId) { "Refusing cross-user profile observation" }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(
                            UserProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun updatePreferredLanguage(languageCode: String): Result<Unit> {
        val uid = auth.currentUser?.uid
        val path = "users/${uid ?: "unauthenticated"}"
        return try {
            val activeUid = requireUserId()
            val lang = if (languageCode == "ur") "ur" else "en"
            db.collection("users").document(activeUid).update(
                mapOf(
                    "preferredLanguage" to lang,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun recordGenerationUsage(
        featureType: String,
        modelName: String,
        status: String,
        errorMessage: String,
        latencyMs: Long
    ): Result<Unit> {
        val uid = auth.currentUser?.uid
        val logPath = "api_logs"
        return try {
            val activeUid = requireUserId()
            val userEmail = auth.currentUser?.email.orEmpty().take(120)
            val today = todayDateKey()

            val userRef = db.collection("users").document(activeUid)
            val userSnap = userRef.get().await()
            if (userSnap.exists()) {
                val existingDate = userSnap.getString("lastUsageDate").orEmpty()
                if (existingDate != today) {
                    userRef.update(
                        mapOf(
                            "generationsToday" to if (status == "SUCCESS") 1L else 0L,
                            "lastUsageDate" to today,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else if (status == "SUCCESS") {
                    userRef.update(
                        mapOf(
                            "generationsToday" to FieldValue.increment(1L),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            val logRef = db.collection("api_logs").document()
            val logPayload = mapOf(
                "userId" to activeUid,
                "userEmail" to userEmail,
                "featureType" to featureType,
                "modelName" to modelName.take(80),
                "status" to if (status == "SUCCESS") "SUCCESS" else "ERROR",
                "errorMessage" to errorMessage.take(500),
                "latencyMs" to latencyMs.coerceIn(0L, 300_000L),
                "createdAt" to FieldValue.serverTimestamp()
            )
            logRef.set(logPayload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, logPath)
            Result.failure(e)
        }
    }

    fun observeCreations(userId: String): Flow<List<CreationItem>> = flow {
        val uid = requireUserId()
        require(uid == userId) { "Refusing cross-user creations observation" }
        val path = "users/$uid/creations"
        emitAll(
            db.collection("users").document(uid).collection("creations")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CreationItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveCreation(item: CreationItem): Result<String> {
        val uid = auth.currentUser?.uid
        var path = "users/${uid ?: "unauthenticated"}/creations"
        return try {
            val activeUid = requireUserId()
            val docRef = db.collection("users").document(activeUid).collection("creations").document()
            path = docRef.path
            val payload = mapOf(
                "userId" to activeUid,
                "title" to item.title.trim().take(120).ifBlank { "Untitled Design" },
                "category" to item.category,
                "businessName" to item.businessName.take(120),
                "description" to item.description.take(2000),
                "promptUsed" to item.promptUsed.take(3000),
                "language" to item.language,
                "aspectRatio" to item.aspectRatio.take(20),
                "localFileName" to item.localFileName.take(200),
                "textContent" to item.textContent.take(12000),
                "hasMedia" to item.hasMedia,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun renameCreation(creationId: String, newTitle: String): Result<Unit> {
        val uid = auth.currentUser?.uid
        val path = "users/${uid ?: "unauthenticated"}/creations/$creationId"
        return try {
            val activeUid = requireUserId()
            require(creationId.isNotBlank())
            val sanitized = newTitle.trim().take(120)
            require(sanitized.isNotBlank()) { "Title cannot be empty" }
            db.collection("users").document(activeUid)
                .collection("creations").document(creationId)
                .update(
                    mapOf(
                        "title" to sanitized,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCreation(creationId: String): Result<Unit> {
        val uid = auth.currentUser?.uid
        val path = "users/${uid ?: "unauthenticated"}/creations/$creationId"
        return try {
            val activeUid = requireUserId()
            require(creationId.isNotBlank())
            db.collection("users").document(activeUid)
                .collection("creations").document(creationId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- ADMIN MONITORING & USER QUOTA CONTROLS ---

    fun observeAllUsersForAdmin(): Flow<List<UserProfile>> = flow {
        val uid = requireUserId()
        val path = "users"
        emitAll(
            db.collection("users")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        UserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAllApiLogsForAdmin(): Flow<List<ApiUsageLog>> = flow {
        val uid = requireUserId()
        val path = "api_logs"
        emitAll(
            db.collection("api_logs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ApiUsageLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun adminUpdateUser(
        targetUserId: String,
        dailyLimit: Long,
        blocked: Boolean
    ): Result<Unit> {
        val path = "users/$targetUserId"
        return try {
            requireUserId()
            require(targetUserId.isNotBlank())
            val safeLimit = dailyLimit.coerceIn(1L, 500L)
            db.collection("users").document(targetUserId).update(
                mapOf(
                    "dailyLimit" to safeLimit,
                    "blocked" to blocked,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }
}
