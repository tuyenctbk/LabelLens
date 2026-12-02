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

    // ---- Family Shield Profiles ----

    fun observeProfiles(userId: String): Flow<List<FamilyProfile>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid/profiles"
        emitAll(
            db.collection("users").document(uid).collection("profiles")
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

    suspend fun saveProfile(profile: FamilyProfile): Result<Unit> {
        val isCreate = profile.id.isBlank()
        val uid = auth.currentUser?.uid
        val op = if (isCreate) OperationType.CREATE else OperationType.UPDATE
        var path = "users/${uid ?: "unauthenticated"}/profiles"
        return try {
            val activeUid = requireUserId()
            val name = profile.name.trim().take(40)
            require(name.isNotEmpty()) { "Profile name cannot be empty." }
            val roleTag = profile.roleTag.trim().ifBlank { "Adult" }.take(30)

            val colRef = db.collection("users").document(activeUid).collection("profiles")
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
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/profiles/$profileId"
        return try {
            val uid = requireUserId()
            require(profileId.isNotBlank()) { "Profile ID is required." }
            val docRef = db.collection("users").document(uid).collection("profiles").document(profileId)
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
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/profiles/$profileId"
        return try {
            val uid = requireUserId()
            require(profileId.isNotBlank()) { "Profile ID is required." }
            val docRef = db.collection("users").document(uid).collection("profiles").document(profileId)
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

    fun observeShelf(userId: String): Flow<List<ShelfProduct>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid/shelf"
        emitAll(
            db.collection("users").document(uid).collection("shelf")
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

    suspend fun saveShelfProduct(product: ShelfProduct): Result<Unit> {
        val isCreate = product.id.isBlank()
        val op = if (isCreate) OperationType.CREATE else OperationType.UPDATE
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/shelf"
        return try {
            val uid = requireUserId()
            val name = product.productName.trim().take(100)
            require(name.isNotEmpty()) { "Product name cannot be empty." }
            val brand = product.brand.trim().take(80)
            val step = StepCategory.fromRaw(product.stepCategory).name
            val time = RoutineTime.fromRaw(product.routineTime).name
            val notes = product.notes.trim().take(300)
            val actives = product.activeKeys.map { it.trim().uppercase() }.filter { it.isNotBlank() }.distinct().take(20)

            val colRef = db.collection("users").document(uid).collection("shelf")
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
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/shelf/$productId"
        return try {
            val uid = requireUserId()
            require(productId.isNotBlank()) { "Product ID is required." }
            val docRef = db.collection("users").document(uid).collection("shelf").document(productId)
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

    fun observeScans(userId: String): Flow<List<ScanRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid/scans"
        emitAll(
            db.collection("users").document(uid).collection("scans")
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

    suspend fun saveScanRecord(scan: ScanRecord): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/scans"
        return try {
            val uid = requireUserId()
            val colRef = db.collection("users").document(uid).collection("scans")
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
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/scans/$scanId"
        return try {
            val uid = requireUserId()
            require(scanId.isNotBlank()) { "Scan ID is required." }
            val docRef = db.collection("users").document(uid).collection("scans").document(scanId)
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
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/scans/$scanId"
        return try {
            val uid = requireUserId()
            require(scanId.isNotBlank()) { "Scan ID is required." }
            val trimmed = newName.trim().take(120)
            require(trimmed.isNotEmpty()) { "Name cannot be empty." }
            val docRef = db.collection("users").document(uid).collection("scans").document(scanId)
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
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/scans/$scanId"
        return try {
            val uid = requireUserId()
            require(scanId.isNotBlank()) { "Scan ID is required." }
            val docRef = db.collection("users").document(uid).collection("scans").document(scanId)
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
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
        }
    }
}
