package com.example.data

import android.content.Context
import com.example.R
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.domain.GlossaryCategory
import com.example.domain.GlossaryTerm
import com.example.domain.QuickTranslation
import com.example.domain.SubtitleFormat
import com.example.domain.SubtitleProject
import com.example.domain.TranslationStyle
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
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

class TwinSubRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("Vui lòng đăng nhập bằng Google trước khi truy cập dữ liệu đám mây.")
        if (expectedUserId != null && uid != expectedUserId) {
            throw IllegalStateException("Phiên đăng nhập đã thay đổi; hủy thao tác ghi chéo người dùng.")
        }
        return uid
    }

    fun observeProjects(userId: String): Flow<List<SubtitleProject>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/projects"
        emitAll(
            db.collection("users").document(userId).collection("projects")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SubtitleProject::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeGlossary(userId: String): Flow<List<GlossaryTerm>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/glossary"
        emitAll(
            db.collection("users").document(userId).collection("glossary")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        GlossaryTerm::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeHistory(userId: String): Flow<List<QuickTranslation>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/history"
        emitAll(
            db.collection("users").document(userId).collection("history")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        QuickTranslation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveProject(
        userId: String,
        existingProjectId: String?,
        title: String,
        sourceLang: String,
        targetLang: String,
        style: TranslationStyle,
        contextNote: String,
        format: SubtitleFormat,
        cueCount: Int,
        translatedCount: Int,
        rawSrt: String,
        translatedSrt: String
    ): Result<String> {
        val op = if (existingProjectId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE
        var docPath = "users/$userId/projects"
        return try {
            val uid = requireUserId(userId)
            val safeTitle = title.trim().ifBlank { "Dự án phụ đề mới" }.take(120)
            val safeContext = contextNote.trim().take(600)
            val safeRaw = rawSrt.take(250_000)
            val safeTranslated = translatedSrt.take(250_000)
            val safeCueCount = cueCount.coerceIn(0, 5000).toLong()
            val safeTranslatedCount = translatedCount.coerceIn(0, 5000).toLong()

            val projectsCol = db.collection("users").document(uid).collection("projects")
            if (existingProjectId.isNullOrBlank()) {
                val docRef = projectsCol.document()
                docPath = docRef.path
                val payload = mapOf(
                    "userId" to uid,
                    "title" to safeTitle,
                    "sourceLang" to sourceLang.take(32),
                    "targetLang" to targetLang.take(32),
                    "style" to style.name,
                    "contextNote" to safeContext,
                    "format" to format.name,
                    "cueCount" to safeCueCount,
                    "translatedCount" to safeTranslatedCount,
                    "rawSrt" to safeRaw,
                    "translatedSrt" to safeTranslated,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
                Result.success(docRef.id)
            } else {
                val docRef = projectsCol.document(existingProjectId)
                docPath = docRef.path
                val updates = mapOf(
                    "title" to safeTitle,
                    "sourceLang" to sourceLang.take(32),
                    "targetLang" to targetLang.take(32),
                    "style" to style.name,
                    "contextNote" to safeContext,
                    "format" to format.name,
                    "cueCount" to safeCueCount,
                    "translatedCount" to safeTranslatedCount,
                    "rawSrt" to safeRaw,
                    "translatedSrt" to safeTranslated,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updates).await()
                Result.success(existingProjectId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, op, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteProject(userId: String, projectId: String): Result<Unit> {
        val docPath = "users/$userId/projects/$projectId"
        return try {
            val uid = requireUserId(userId)
            require(projectId.isNotBlank()) { "Project ID must not be blank" }
            db.collection("users").document(uid)
                .collection("projects").document(projectId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveGlossaryTerm(
        userId: String,
        existingTermId: String?,
        sourceTerm: String,
        targetTerm: String,
        category: GlossaryCategory,
        note: String
    ): Result<String> {
        val op = if (existingTermId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE
        var docPath = "users/$userId/glossary"
        return try {
            val uid = requireUserId(userId)
            val safeSource = sourceTerm.trim().take(120)
            val safeTarget = targetTerm.trim().take(120)
            require(safeSource.isNotEmpty() && safeTarget.isNotEmpty()) {
                "Vui lòng nhập đầy đủ từ gốc và nghĩa dịch."
            }
            val safeNote = note.trim().take(250)
            val col = db.collection("users").document(uid).collection("glossary")
            if (existingTermId.isNullOrBlank()) {
                val docRef = col.document()
                docPath = docRef.path
                val payload = mapOf(
                    "userId" to uid,
                    "sourceTerm" to safeSource,
                    "targetTerm" to safeTarget,
                    "category" to category.name,
                    "note" to safeNote,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
                Result.success(docRef.id)
            } else {
                val docRef = col.document(existingTermId)
                docPath = docRef.path
                val updates = mapOf(
                    "sourceTerm" to safeSource,
                    "targetTerm" to safeTarget,
                    "category" to category.name,
                    "note" to safeNote,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updates).await()
                Result.success(existingTermId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, op, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteGlossaryTerm(userId: String, termId: String): Result<Unit> {
        val docPath = "users/$userId/glossary/$termId"
        return try {
            val uid = requireUserId(userId)
            require(termId.isNotBlank()) { "Term ID must not be blank" }
            db.collection("users").document(uid)
                .collection("glossary").document(termId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveQuickTranslation(
        userId: String,
        sourceText: String,
        translatedText: String,
        sourceLang: String,
        targetLang: String,
        style: TranslationStyle,
        notes: String
    ): Result<String> {
        var docPath = "users/$userId/history"
        return try {
            val uid = requireUserId(userId)
            val safeSource = sourceText.trim().take(5000)
            val safeTarget = translatedText.trim().take(5000)
            require(safeSource.isNotEmpty() && safeTarget.isNotEmpty()) {
                "Nội dung dịch không được để trống."
            }
            val docRef = db.collection("users").document(uid).collection("history").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "sourceText" to safeSource,
                "translatedText" to safeTarget,
                "sourceLang" to sourceLang.take(32),
                "targetLang" to targetLang.take(32),
                "style" to style.name,
                "notes" to notes.trim().take(3000),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteQuickTranslation(userId: String, entryId: String): Result<Unit> {
        val docPath = "users/$userId/history/$entryId"
        return try {
            val uid = requireUserId(userId)
            require(entryId.isNotBlank()) { "History ID must not be blank" }
            db.collection("users").document(uid)
                .collection("history").document(entryId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
