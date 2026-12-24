package com.laiza.worker.data.repository

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.laiza.worker.core.utils.Resource
import com.laiza.worker.core.utils.FirebaseStorageHelper
import com.laiza.worker.core.local.dao.EmployeeDao
import com.laiza.worker.core.local.entity.EmployeeEntity
import com.laiza.worker.domain.models.Employee
import com.laiza.worker.domain.repository.EmployeeRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

import com.laiza.worker.core.utils.normalizePhone
import com.laiza.worker.domain.models.Role
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

class EmployeeRepositoryImpl @Inject constructor(
    private val employeeDao: EmployeeDao,
    private val firestore: FirebaseFirestore,
    private val storageHelper: FirebaseStorageHelper,
    @ApplicationContext private val context: Context
) : EmployeeRepository {

    override fun getEmployee(id: String): Flow<Employee?> {
        return employeeDao.getEmployeeById(id).map { it?.toDomain() }
    }

    override fun getEmployeeLive(phone: String): Flow<Employee?> {
        val normalized = normalizePhone(phone)
        return callbackFlow {
            val listener = firestore.collection("employees").document(normalized)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        trySend(null)
                        return@addSnapshotListener
                    }
                    if (snapshot != null && snapshot.exists()) {
                        val doc = snapshot
                        val emp = Employee(
                            id = doc.getString("id") ?: doc.id,
                            name = doc.getString("name") ?: "",
                            phone = doc.getString("phone") ?: doc.id,
                            joiningDate = doc.getString("joiningDate") ?: "",
                            monthlySalary = doc.getDouble("monthlySalary") ?: 0.0,
                            profilePhotoUrl = doc.getString("profilePhotoUrl"),
                            attendancePercentage = doc.getDouble("attendancePercentage") ?: 0.0,
                            role = Role.fromFirestore(doc.getString("role")),
                            creditBalance = doc.getDouble("creditBalance") ?: 0.0,
                            openingBalance = doc.getDouble("openingBalance") ?: 0.0,
                            oldKharcha = doc.getDouble("oldKharcha") ?: 0.0,
                            dailySignInTime = doc.getString("dailySignInTime") ?: "",
                            dailySignOutTime = doc.getString("dailySignOutTime") ?: "",
                            salaryRemaining = doc.getDouble("salaryRemaining"),
                            salaryPaidThisPeriod = doc.getDouble("salaryPaidThisPeriod")
                        )
                        repositoryScope.launch {
                            try {
                                employeeDao.insertEmployee(EmployeeEntity.fromDomain(emp))
                            } catch (_: Exception) {}
                        }
                        trySend(emp)
                    } else {
                        trySend(null)
                    }
                }
            awaitClose { listener.remove() }
        }
    }

    override fun getAllEmployees(): Flow<List<Employee>> {
        // Trigger background fetch from Firestore to refresh local Room DB
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val list = fetchEmployeesFromFirestore()
                for (emp in list) {
                    employeeDao.insertEmployee(EmployeeEntity.fromDomain(emp))
                }
            } catch (e: Exception) {
                // Ignore sync fail
            }
        }
        return employeeDao.getAllEmployees().map { list -> list.map { it.toDomain() } }
    }

    private val repositoryScope = CoroutineScope(Dispatchers.IO)

    init {
        firestore.collection("employees").addSnapshotListener { snapshots, error ->
            if (error != null) {
                error.printStackTrace()
                return@addSnapshotListener
            }
            if (snapshots != null) {
                repositoryScope.launch {
                    for (docChange in snapshots.documentChanges) {
                        val doc = docChange.document
                        val phone = doc.getString("phone") ?: doc.id
                        if (docChange.type == com.google.firebase.firestore.DocumentChange.Type.REMOVED) {
                            try {
                                employeeDao.deleteEmployeeById(phone)
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        } else {
                            val emp = Employee(
                                id = doc.getString("id") ?: doc.id,
                                name = doc.getString("name") ?: "",
                                phone = phone,
                                joiningDate = doc.getString("joiningDate") ?: "",
                                monthlySalary = doc.getDouble("monthlySalary") ?: 0.0,
                                profilePhotoUrl = doc.getString("profilePhotoUrl"),
                                attendancePercentage = doc.getDouble("attendancePercentage") ?: 0.0,
                                role = com.laiza.worker.domain.models.Role.fromFirestore(doc.getString("role")),
                                creditBalance = doc.getDouble("creditBalance") ?: 0.0,
                                openingBalance = doc.getDouble("openingBalance") ?: 0.0,
                                oldKharcha = doc.getDouble("oldKharcha") ?: 0.0,
                                dailySignInTime = doc.getString("dailySignInTime") ?: "",
                                dailySignOutTime = doc.getString("dailySignOutTime") ?: "",
                                salaryRemaining = doc.getDouble("salaryRemaining"),
                                salaryPaidThisPeriod = doc.getDouble("salaryPaidThisPeriod")
                            )
                            try {
                                employeeDao.insertEmployee(EmployeeEntity.fromDomain(emp))
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }
                    }
                }
            }
        }
    }

    override fun addEmployee(employee: Employee): Flow<Resource<Unit>> = flow {
        try {
            employeeDao.insertEmployee(EmployeeEntity.fromDomain(employee))
            emit(Resource.Success(Unit))
        } catch (e: Exception) {
            emit(Resource.Error(e.message ?: "Failed to save locally"))
            return@flow
        }

        repositoryScope.launch {
            try {
                var finalEmployee = employee
                val localPath = employee.profilePhotoUrl
                if (!localPath.isNullOrBlank() && !localPath.startsWith("http")) {
                    val downloadUrl = storageHelper.uploadImage(context, localPath, "employee_profiles")
                    if (downloadUrl != null) {
                        finalEmployee = employee.copy(profilePhotoUrl = downloadUrl)
                        employeeDao.insertEmployee(EmployeeEntity.fromDomain(finalEmployee))
                    }
                }
                saveEmployeeToFirestore(finalEmployee)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun updateEmployee(employee: Employee): Flow<Resource<Unit>> = flow {
        try {
            employeeDao.updateEmployee(EmployeeEntity.fromDomain(employee))
            emit(Resource.Success(Unit))
        } catch (e: Exception) {
            emit(Resource.Error(e.message ?: "Failed to update locally"))
            return@flow
        }

        repositoryScope.launch {
            try {
                var finalEmployee = employee
                val localPath = employee.profilePhotoUrl
                if (!localPath.isNullOrBlank() && !localPath.startsWith("http")) {
                    val downloadUrl = storageHelper.uploadImage(context, localPath, "employee_profiles")
                    if (downloadUrl != null) {
                        finalEmployee = employee.copy(profilePhotoUrl = downloadUrl)
                        employeeDao.updateEmployee(EmployeeEntity.fromDomain(finalEmployee))
                    }
                }
                saveEmployeeToFirestore(finalEmployee)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun deleteEmployee(id: String): Flow<Resource<Unit>> = flow {
        try {
            employeeDao.deleteEmployeeById(id)
            emit(Resource.Success(Unit))
        } catch (e: Exception) {
            emit(Resource.Error(e.message ?: "Failed to delete locally"))
            return@flow
        }

        repositoryScope.launch {
            try {
                deleteEmployeeFromFirestore(id)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun searchEmployees(query: String): Flow<List<Employee>> {
        val searchQuery = "%$query%"
        return employeeDao.searchEmployees(searchQuery).map { list -> list.map { it.toDomain() } }
    }

    private suspend fun fetchEmployeesFromFirestore(): List<Employee> = suspendCancellableCoroutine { continuation ->
        firestore.collection("employees").get()
            .addOnSuccessListener { querySnapshot ->
                val list = querySnapshot.map { doc ->
                    Employee(
                        id = doc.getString("id") ?: doc.id,
                        name = doc.getString("name") ?: "",
                        phone = doc.getString("phone") ?: "",
                        joiningDate = doc.getString("joiningDate") ?: "",
                        monthlySalary = doc.getDouble("monthlySalary") ?: 0.0,
                        profilePhotoUrl = doc.getString("profilePhotoUrl"),
                        attendancePercentage = doc.getDouble("attendancePercentage") ?: 0.0,
                        role = com.laiza.worker.domain.models.Role.fromFirestore(doc.getString("role")),
                        creditBalance = doc.getDouble("creditBalance") ?: 0.0,
                        openingBalance = doc.getDouble("openingBalance") ?: 0.0,
                        oldKharcha = doc.getDouble("oldKharcha") ?: 0.0,
                        dailySignInTime = doc.getString("dailySignInTime") ?: "",
                        dailySignOutTime = doc.getString("dailySignOutTime") ?: "",
                        salaryRemaining = doc.getDouble("salaryRemaining"),
                        salaryPaidThisPeriod = doc.getDouble("salaryPaidThisPeriod")
                    )
                }
                continuation.resume(list)
            }
            .addOnFailureListener { err ->
                continuation.resumeWithException(err)
            }
    }

    private suspend fun saveEmployeeToFirestore(employee: Employee): Unit = suspendCancellableCoroutine { continuation ->
        // Merge so admin-only fields (custom shift, password, etc.) are not wiped.
        val data = hashMapOf<String, Any>(
            "id" to employee.id,
            "name" to employee.name,
            "phone" to employee.phone,
            "joiningDate" to employee.joiningDate,
            "monthlySalary" to employee.monthlySalary,
            "profilePhotoUrl" to (employee.profilePhotoUrl ?: ""),
            "attendancePercentage" to employee.attendancePercentage,
            "role" to employee.role.name,
            "creditBalance" to employee.creditBalance,
            "openingBalance" to employee.openingBalance
        )
        if (employee.dailySignInTime.isNotBlank()) {
            data["dailySignInTime"] = employee.dailySignInTime
        }
        if (employee.dailySignOutTime.isNotBlank()) {
            data["dailySignOutTime"] = employee.dailySignOutTime
        }
        firestore.collection("employees").document(employee.phone)
            .set(data, SetOptions.merge())
            .addOnSuccessListener { continuation.resume(Unit) }
            .addOnFailureListener { err -> continuation.resumeWithException(err) }
    }

    private suspend fun deleteEmployeeFromFirestore(phone: String): Unit = suspendCancellableCoroutine { continuation ->
        firestore.collection("employees").document(phone).delete()
            .addOnSuccessListener { continuation.resume(Unit) }
            .addOnFailureListener { err -> continuation.resumeWithException(err) }
    }
}
