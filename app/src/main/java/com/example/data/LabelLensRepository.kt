package com.example.data

import android.content.Context
import com.example.R
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class LabelLensRepository(
    private val db: FirebaseFirestore? = null,
    private val auth: FirebaseAuth? = null,
    private val localStore: LocalDataStore? = null
) {
    constructor(db: FirebaseFirestore) : this(
        db = db,
        auth = runCatching { Firebase.auth }.getOrNull(),
        localStore = null
    )

    constructor(context: Context) : this(
        context = context.applicationContext,
        databaseId = context.applicationContext.getString(R.string.firestore_database_id).trim()
    )

    private constructor(context: Context, databaseId: String) : this(
        db = databaseId.takeIf { it.isNotEmpty() }?.let { FirebaseFirestore.getInstance(it) },
        auth = if (databaseId.isNotEmpty()) runCatching { Firebase.auth }.getOrNull() else null,
        localStore = if (databaseId.isEmpty()) LocalDataStore(context, LocalDataStore.LOCAL_GUEST_UID) else null
    )

    private val isLocalMode: Boolean
        get() = db == null || localStore != null

    private fun requireUserId(): String {
        if (isLocalMode) return LocalDataStore.LOCAL_GUEST_UID
        return auth?.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    // ---- Family Shield Profiles ----

    fun observeProfiles(userId: String): Flow<List<FamilyProfile>> {
        val store = localStore
        if (db == null && store != null) return store.profiles
        val firestore = db ?: return flow { emit(emptyList()) }
        return flow {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val path = "users/$uid/profiles"
            emitAll(
                firestore.collection("users").document(uid).collection("profiles")
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            FamilyProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).sortedBy { it.createdAt?.seconds ?: Long.MAX_VALUE }
                    }
                    .catch { error ->
                        logStreamErrorIfActive(error, uid, path)
                        throw error
                    }
            )
        }
    }

    suspend fun saveProfile(profile: FamilyProfile): Result<Unit> {
        val store = localStore
        if (db == null && store != null) {
            return runCatching {
                val name = profile.name.trim().take(40)
                require(name.isNotEmpty()) { "Profile name cannot be empty." }
                store.saveProfile(LocalDataStore.LOCAL_GUEST_UID, profile)
            }
        }
        val firestore = db ?: return Result.failure(IllegalStateException("Storage unavailable"))
        val isCreate = profile.id.isBlank()
        val uid = auth?.currentUser?.uid
        val op = if (isCreate) OperationType.CREATE else OperationType.UPDATE
        var path = "users/${uid ?: "unauthenticated"}/profiles"
        return try {
            val activeUid = requireUserId()
            val name = profile.name.trim().take(40)
            require(name.isNotEmpty()) { "Profile name cannot be empty." }
            val roleTag = profile.roleTag.trim().ifBlank { "Adult" }.take(30)

            val colRef = firestore.collection("users").document(activeUid).collection("profiles")
            if (isCreate) {
                val docRef = colRef.document()
                path = docRef.path
                val payload = mapOf(
                    "userId" to activeUid,
                    "name" to name,
                    "roleTag" to roleTag,
                    "active" to profile.active,
                    "allergens" to profile.allergens.distinct().take(30),
                    "dietaryRules" to profile.dietaryRules.distinct().take(20),
                    "skincareRules" to profile.skincareRules.distinct().take(20),
                    "customKeywords" to profile.customKeywords.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(30),
                    "severeAllergyAcknowledged" to profile.severeAllergyAcknowledged,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                val docRef = colRef.document(profile.id)
                path = docRef.path
                val updatePayload = mapOf(
                    "name" to name,
                    "roleTag" to roleTag,
                    "active" to profile.active,
                    "allergens" to profile.allergens.distinct().take(30),
                    "dietaryRules" to profile.dietaryRules.distinct().take(20),
                    "skincareRules" to profile.skincareRules.distinct().take(20),
                    "customKeywords" to profile.customKeywords.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(30),
                    "severeAllergyAcknowledged" to profile.severeAllergyAcknowledged,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, op, path)
            Result.failure(e)
        }
    }

    suspend fun toggleProfileActive(profileId: String, active: Boolean): Result<Unit> {
        val store = localStore
        if (db == null && store != null) {
            return runCatching {
                require(profileId.isNotBlank()) { "Profile ID is required." }
                store.toggleProfileActive(profileId, active)
            }
        }
        val firestore = db ?: return Result.failure(IllegalStateException("Storage unavailable"))
        var path = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/profiles/$profileId"
        return try {
            val uid = requireUserId()
            require(profileId.isNotBlank()) { "Profile ID is required." }
            val docRef = firestore.collection("users").document(uid).collection("profiles").document(profileId)
            path = docRef.path
            docRef.update(
                mapOf(
                    "active" to active,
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

    suspend fun deleteProfile(profileId: String): Result<Unit> {
        val store = localStore
        if (db == null && store != null) {
            return runCatching {
                require(profileId.isNotBlank()) { "Profile ID is required." }
                store.deleteProfile(profileId)
            }
        }
        val firestore = db ?: return Result.failure(IllegalStateException("Storage unavailable"))
        var path = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/profiles/$profileId"
        return try {
            val uid = requireUserId()
            require(profileId.isNotBlank()) { "Profile ID is required." }
            val docRef = firestore.collection("users").document(uid).collection("profiles").document(profileId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // ---- Skincare Routine Shelf ----

    fun observeShelf(userId: String): Flow<List<ShelfProduct>> {
        val store = localStore
        if (db == null && store != null) return store.shelf
        val firestore = db ?: return flow { emit(emptyList()) }
        return flow {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val path = "users/$uid/shelf"
            emitAll(
                firestore.collection("users").document(uid).collection("shelf")
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            ShelfProduct::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                    }
                    .catch { error ->
                        logStreamErrorIfActive(error, uid, path)
                        throw error
                    }
            )
        }
    }

    suspend fun saveShelfProduct(product: ShelfProduct): Result<Unit> {
        val store = localStore
        if (db == null && store != null) {
            return runCatching {
                require(product.productName.trim().isNotEmpty()) { "Product name cannot be empty." }
                store.saveShelfProduct(LocalDataStore.LOCAL_GUEST_UID, product)
            }
        }
        val firestore = db ?: return Result.failure(IllegalStateException("Storage unavailable"))
        val isCreate = product.id.isBlank()
        val op = if (isCreate) OperationType.CREATE else OperationType.UPDATE
        var path = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/shelf"
        return try {
            val uid = requireUserId()
            val name = product.productName.trim().take(100)
            require(name.isNotEmpty()) { "Product name cannot be empty." }
            val brand = product.brand.trim().take(80)
            val step = StepCategory.fromRaw(product.stepCategory).name
            val time = RoutineTime.fromRaw(product.routineTime).name
            val notes = product.notes.trim().take(300)
            val actives = product.activeKeys.map { it.trim().uppercase() }.filter { it.isNotBlank() }.distinct().take(20)

            val colRef = firestore.collection("users").document(uid).collection("shelf")
            if (isCreate) {
                val docRef = colRef.document()
                path = docRef.path
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "productName" to name,
                        "brand" to brand,
                        "stepCategory" to step,
                        "routineTime" to time,
                        "activeKeys" to actives,
                        "notes" to notes,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val docRef = colRef.document(product.id)
                path = docRef.path
                docRef.update(
                    mapOf(
                        "productName" to name,
                        "brand" to brand,
                        "stepCategory" to step,
                        "routineTime" to time,
                        "activeKeys" to actives,
                        "notes" to notes,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, op, path)
            Result.failure(e)
        }
    }

    suspend fun deleteShelfProduct(productId: String): Result<Unit> {
        val store = localStore
        if (db == null && store != null) {
            return runCatching {
                require(productId.isNotBlank()) { "Product ID is required." }
                store.deleteShelfProduct(productId)
            }
        }
        val firestore = db ?: return Result.failure(IllegalStateException("Storage unavailable"))
        var path = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/shelf/$productId"
        return try {
            val uid = requireUserId()
            require(productId.isNotBlank()) { "Product ID is required." }
            val docRef = firestore.collection("users").document(uid).collection("shelf").document(productId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // ---- Decoded Scan History ----

    fun observeScans(userId: String): Flow<List<ScanRecord>> {
        val store = localStore
        if (db == null && store != null) return store.scans
        val firestore = db ?: return flow { emit(emptyList()) }
        return flow {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val path = "users/$uid/scans"
            emitAll(
                firestore.collection("users").document(uid).collection("scans")
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            ScanRecord::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                    }
                    .catch { error ->
                        logStreamErrorIfActive(error, uid, path)
                        throw error
                    }
            )
        }
    }

    suspend fun saveScanRecord(scan: ScanRecord): Result<String> {
        val store = localStore
        if (db == null && store != null) {
            return runCatching { store.saveScanRecord(LocalDataStore.LOCAL_GUEST_UID, scan) }
        }
        val firestore = db ?: return Result.failure(IllegalStateException("Storage unavailable"))
        var path = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/scans"
        return try {
            val uid = requireUserId()
            val colRef = firestore.collection("users").document(uid).collection("scans")
            val docRef = colRef.document()
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "productName" to scan.productName.trim().ifBlank { "Decoded Label" }.take(120),
                "category" to scan.categoryEnum().name,
                "detectedLanguage" to scan.detectedLanguage.trim().ifBlank { "English" }.take(40),
                "overallTier" to scan.tierEnum().name,
                "plainEnglishSummary" to scan.plainEnglishSummary.trim().ifBlank { "Decoded successfully." }.take(1500),
                "rawExtractedText" to scan.rawExtractedText.take(6000),
                "crossContaminationWarning" to scan.crossContaminationWarning.take(500),
                "checkedProfileNames" to scan.checkedProfileNames.take(20),
                "flaggedCount" to scan.flaggedCount.coerceIn(0L, 200L),
                "cautionCount" to scan.cautionCount.coerceIn(0L, 200L),
                "conflictWarnings" to scan.conflictWarnings.take(20),
                "ingredients" to scan.ingredients.take(120),
                "favorite" to scan.favorite,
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

    suspend fun toggleScanFavorite(scanId: String, favorite: Boolean): Result<Unit> {
        val store = localStore
        if (db == null && store != null) {
            return runCatching {
                require(scanId.isNotBlank()) { "Scan ID is required." }
                store.toggleScanFavorite(scanId, favorite)
            }
        }
        val firestore = db ?: return Result.failure(IllegalStateException("Storage unavailable"))
        var path = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/scans/$scanId"
        return try {
            val uid = requireUserId()
            require(scanId.isNotBlank()) { "Scan ID is required." }
            val docRef = firestore.collection("users").document(uid).collection("scans").document(scanId)
            path = docRef.path
            docRef.update(
                mapOf(
                    "favorite" to favorite,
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

    suspend fun renameScanRecord(scanId: String, newName: String): Result<Unit> {
        val store = localStore
        if (db == null && store != null) {
            return runCatching {
                require(scanId.isNotBlank()) { "Scan ID is required." }
                require(newName.trim().isNotEmpty()) { "Name cannot be empty." }
                store.renameScanRecord(scanId, newName)
            }
        }
        val firestore = db ?: return Result.failure(IllegalStateException("Storage unavailable"))
        var path = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/scans/$scanId"
        return try {
            val uid = requireUserId()
            require(scanId.isNotBlank()) { "Scan ID is required." }
            val trimmed = newName.trim().take(120)
            require(trimmed.isNotEmpty()) { "Name cannot be empty." }
            val docRef = firestore.collection("users").document(uid).collection("scans").document(scanId)
            path = docRef.path
            docRef.update(
                mapOf(
                    "productName" to trimmed,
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

    suspend fun deleteScanRecord(scanId: String): Result<Unit> {
        val store = localStore
        if (db == null && store != null) {
            return runCatching {
                require(scanId.isNotBlank()) { "Scan ID is required." }
                store.deleteScanRecord(scanId)
            }
        }
        val firestore = db ?: return Result.failure(IllegalStateException("Storage unavailable"))
        var path = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/scans/$scanId"
        return try {
            val uid = requireUserId()
            require(scanId.isNotBlank()) { "Scan ID is required." }
            val docRef = firestore.collection("users").document(uid).collection("scans").document(scanId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun logStreamErrorIfActive(error: Throwable, uid: String, path: String) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
        }
    }
}
