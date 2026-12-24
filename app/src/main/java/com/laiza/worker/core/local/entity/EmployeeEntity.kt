package com.laiza.worker.core.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.laiza.worker.domain.models.Employee
import com.laiza.worker.domain.models.Role

@Entity(tableName = "employees")
data class EmployeeEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val phone: String,
    val joiningDate: String,
    val monthlySalary: Double,
    val profilePhotoUrl: String?,
    val attendancePercentage: Double = 0.0,
    val role: String = Role.STAFF.name,
    val creditBalance: Double = 0.0,
    val openingBalance: Double = 0.0,
    val oldKharcha: Double = 0.0,
    val dailySignInTime: String = "",
    val dailySignOutTime: String = "",
    val salaryRemaining: Double? = null,
    val salaryPaidThisPeriod: Double? = null
) {
    fun toDomain(): Employee {
        return Employee(
            id = id,
            name = name,
            phone = phone,
            joiningDate = joiningDate,
            monthlySalary = monthlySalary,
            profilePhotoUrl = profilePhotoUrl,
            attendancePercentage = attendancePercentage,
            role = Role.fromFirestore(role),
            creditBalance = creditBalance,
            openingBalance = openingBalance,
            oldKharcha = oldKharcha,
            dailySignInTime = dailySignInTime,
            dailySignOutTime = dailySignOutTime,
            salaryRemaining = salaryRemaining,
            salaryPaidThisPeriod = salaryPaidThisPeriod
        )
    }

    companion object {
        fun fromDomain(domain: Employee): EmployeeEntity {
            return EmployeeEntity(
                id = domain.id,
                name = domain.name,
                phone = domain.phone,
                joiningDate = domain.joiningDate,
                monthlySalary = domain.monthlySalary,
                profilePhotoUrl = domain.profilePhotoUrl,
                attendancePercentage = domain.attendancePercentage,
                role = domain.role.name,
                creditBalance = domain.creditBalance,
                openingBalance = domain.openingBalance,
                oldKharcha = domain.oldKharcha,
                dailySignInTime = domain.dailySignInTime,
                dailySignOutTime = domain.dailySignOutTime,
                salaryRemaining = domain.salaryRemaining,
                salaryPaidThisPeriod = domain.salaryPaidThisPeriod
            )
        }
    }
}
