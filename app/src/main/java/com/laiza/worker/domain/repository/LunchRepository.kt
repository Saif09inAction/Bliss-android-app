package com.laiza.worker.domain.repository

import com.laiza.worker.domain.models.EmployeeLunchSettings
import com.laiza.worker.domain.models.LunchLocation
import com.laiza.worker.domain.models.LunchRecord
import kotlinx.coroutines.flow.Flow

interface LunchRepository {
    fun observeLunchSettings(employeeId: String): Flow<EmployeeLunchSettings?>
    fun observeLunchRecords(employeeId: String): Flow<List<LunchRecord>>
    suspend fun startLunch(
        employeeId: String,
        actorName: String,
        actorRole: String,
        schedule: EmployeeLunchSettings?,
        location: LunchLocation
    ): Result<LunchRecord>
    suspend fun endLunch(
        record: LunchRecord,
        actorName: String,
        actorRole: String,
        location: LunchLocation
    ): Result<Unit>
}
