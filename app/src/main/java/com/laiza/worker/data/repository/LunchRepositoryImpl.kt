package com.laiza.worker.data.repository

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.laiza.worker.domain.models.EmployeeLunchSettings
import com.laiza.worker.domain.models.LunchAuditEntry
import com.laiza.worker.domain.models.LunchLocation
import com.laiza.worker.domain.models.LunchRecord
import com.laiza.worker.domain.models.LunchRecordStatus
import com.laiza.worker.domain.models.LunchTimeCalculator
import com.laiza.worker.domain.repository.LunchRepository
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID
import javax.inject.Inject

class LunchRepositoryImpl @Inject constructor(
    private val firestore: FirebaseFirestore
) : LunchRepository {

    companion object {
        const val SETTINGS_COLLECTION = "EmployeeLunchSettings"
        const val RECORDS_COLLECTION = "LunchRecords"
    }

    override fun observeLunchSettings(employeeId: String): Flow<EmployeeLunchSettings?> = callbackFlow {
        val reg = firestore.collection(SETTINGS_COLLECTION)
            .document(employeeId)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    trySend(null)
                    return@addSnapshotListener
                }
                if (snap != null && snap.exists()) {
                    trySend(
                        EmployeeLunchSettings(
                            employeeId = snap.getString("employeeId") ?: snap.id,
                            scheduledStartTime = LunchTimeCalculator.normalizeHhMm(snap.getString("scheduledStartTime")),
                            scheduledEndTime = LunchTimeCalculator.normalizeHhMm(snap.getString("scheduledEndTime")),
                            updatedAt = snap.getLong("updatedAt") ?: 0L,
                            updatedBy = snap.getString("updatedBy") ?: ""
                        )
                    )
                } else {
                    trySend(null)
                }
            }
        awaitClose { reg.remove() }
    }

    override fun observeLunchRecords(employeeId: String): Flow<List<LunchRecord>> = callbackFlow {
        val reg = firestore.collection(RECORDS_COLLECTION)
            .whereEqualTo("employeeId", employeeId)
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snap.documents
                    .mapNotNull { doc -> parseRecord(doc) }
                    .sortedWith(
                        compareByDescending<LunchRecord> { it.lunchDate }
                            .thenByDescending { it.actualStartTime }
                    )
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    override suspend fun startLunch(
        employeeId: String,
        actorName: String,
        actorRole: String,
        schedule: EmployeeLunchSettings?,
        location: LunchLocation
    ): Result<LunchRecord> {
        return try {
            // Prevent multiple simultaneous active lunch sessions
            val activeSnap = firestore.collection(RECORDS_COLLECTION)
                .whereEqualTo("employeeId", employeeId)
                .whereEqualTo("status", "IN_PROGRESS")
                .get()
                .await()
            val hasActive = activeSnap.documents.any { it.getLong("actualEndTime") == null }
            if (hasActive) {
                return Result.failure(IllegalStateException("You already have an active lunch session. Please end it first."))
            }

            val now = System.currentTimeMillis()
            val lunchDate = LunchTimeCalculator.todayIso()
            val recordId = UUID.randomUUID().toString()
            val startSnap = LunchTimeCalculator.normalizeHhMm(schedule?.scheduledStartTime)
            val endSnap = LunchTimeCalculator.normalizeHhMm(schedule?.scheduledEndTime)

            val audit = LunchAuditEntry(
                id = UUID.randomUUID().toString(),
                action = "STARTED",
                by = actorName,
                byRole = actorRole,
                at = now,
                summary = "Started lunch at ${LunchTimeCalculator.formatTimestamp(now)}"
            )

            val payload = hashMapOf<String, Any?>(
                "id" to recordId,
                "employeeId" to employeeId,
                "lunchDate" to lunchDate,
                "scheduledStartSnapshot" to startSnap,
                "scheduledEndSnapshot" to endSnap,
                "actualStartTime" to now,
                "actualEndTime" to null,
                "startLocation" to location.toMap(),
                "endLocation" to null,
                "totalDuration" to null,
                "status" to "IN_PROGRESS",
                "createdAt" to now,
                "updatedAt" to now,
                "modifiedBy" to actorName,
                "auditHistory" to listOf(audit.toMap())
            )

            firestore.collection(RECORDS_COLLECTION)
                .document(recordId)
                .set(payload)
                .await()

            Result.success(
                LunchRecord(
                    id = recordId,
                    employeeId = employeeId,
                    lunchDate = lunchDate,
                    scheduledStartSnapshot = startSnap,
                    scheduledEndSnapshot = endSnap,
                    actualStartTime = now,
                    actualEndTime = null,
                    startLocation = location,
                    endLocation = null,
                    totalDuration = null,
                    status = LunchRecordStatus.IN_PROGRESS,
                    createdAt = now,
                    updatedAt = now,
                    modifiedBy = actorName,
                    auditHistory = listOf(audit)
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun endLunch(
        record: LunchRecord,
        actorName: String,
        actorRole: String,
        location: LunchLocation
    ): Result<Unit> {
        return try {
            if (record.status != LunchRecordStatus.IN_PROGRESS || record.actualEndTime != null) {
                return Result.failure(IllegalStateException("This lunch session is already completed."))
            }
            val now = System.currentTimeMillis()
            val duration = LunchTimeCalculator.computeDurationMinutes(record.actualStartTime, now) ?: 0
            val audit = LunchAuditEntry(
                id = UUID.randomUUID().toString(),
                action = "ENDED",
                by = actorName,
                byRole = actorRole,
                at = now,
                summary = "Ended lunch at ${LunchTimeCalculator.formatTimestamp(now)} ($duration min)"
            )
            val nextAudit = (listOf(audit) + record.auditHistory).map { it.toMap() }

            val updates = hashMapOf<String, Any?>(
                "actualEndTime" to now,
                "endLocation" to location.toMap(),
                "totalDuration" to duration,
                "status" to "COMPLETED",
                "updatedAt" to now,
                "modifiedBy" to actorName,
                "auditHistory" to nextAudit
            )

            firestore.collection(RECORDS_COLLECTION)
                .document(record.id)
                .update(updates)
                .await()

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseRecord(doc: DocumentSnapshot): LunchRecord? {
        val actualStart = doc.getLong("actualStartTime") ?: 0L
        val actualEnd = doc.getLong("actualEndTime")?.takeIf { it > 0L }
        val statusStr = doc.getString("status") ?: "COMPLETED"
        val status = if (statusStr == "IN_PROGRESS" && actualEnd == null) {
            LunchRecordStatus.IN_PROGRESS
        } else {
            LunchRecordStatus.COMPLETED
        }
        val storedDur = doc.getLong("totalDuration")?.toInt()
        val computedDur = LunchTimeCalculator.computeDurationMinutes(actualStart, actualEnd)
        val rawAudit = doc.get("auditHistory") as? List<*>
        val audit = rawAudit?.mapNotNull { LunchAuditEntry.fromMap(it) }
            ?.sortedByDescending { it.at }
            .orEmpty()

        return LunchRecord(
            id = doc.getString("id") ?: doc.id,
            employeeId = doc.getString("employeeId") ?: "",
            lunchDate = doc.getString("lunchDate") ?: LunchTimeCalculator.todayIso(),
            scheduledStartSnapshot = LunchTimeCalculator.normalizeHhMm(doc.getString("scheduledStartSnapshot")),
            scheduledEndSnapshot = LunchTimeCalculator.normalizeHhMm(doc.getString("scheduledEndSnapshot")),
            actualStartTime = actualStart,
            actualEndTime = actualEnd,
            startLocation = LunchLocation.fromMap(doc.get("startLocation")),
            endLocation = LunchLocation.fromMap(doc.get("endLocation")),
            totalDuration = storedDur ?: computedDur,
            status = status,
            createdAt = doc.getLong("createdAt") ?: actualStart,
            updatedAt = doc.getLong("updatedAt") ?: actualStart,
            modifiedBy = doc.getString("modifiedBy") ?: "",
            auditHistory = audit
        )
    }
}
