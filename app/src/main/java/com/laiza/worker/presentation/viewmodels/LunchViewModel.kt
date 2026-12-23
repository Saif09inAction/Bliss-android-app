package com.laiza.worker.presentation.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.laiza.worker.core.session.SessionManager
import com.laiza.worker.core.utils.LocationHelper
import com.laiza.worker.core.utils.PermissionHelper
import com.laiza.worker.domain.models.EmployeeLunchSettings
import com.laiza.worker.domain.models.LunchLocation
import com.laiza.worker.domain.models.LunchRecord
import com.laiza.worker.domain.models.LunchRecordStatus
import com.laiza.worker.domain.models.LunchTimeCalculator
import com.laiza.worker.domain.repository.LunchRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

data class LunchFeedback(
    val message: String,
    val isError: Boolean = false,
    val isWarning: Boolean = false
)

@HiltViewModel
class LunchViewModel @Inject constructor(
    private val lunchRepository: LunchRepository,
    private val sessionManager: SessionManager,
    private val locationHelper: LocationHelper,
    private val permissionHelper: PermissionHelper
) : ViewModel() {

    private val _settings = MutableStateFlow<EmployeeLunchSettings?>(null)
    val settings: StateFlow<EmployeeLunchSettings?> = _settings.asStateFlow()

    private val _records = MutableStateFlow<List<LunchRecord>>(emptyList())
    val records: StateFlow<List<LunchRecord>> = _records.asStateFlow()

    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _acting = MutableStateFlow(false)
    val acting: StateFlow<Boolean> = _acting.asStateFlow()

    private val _feedback = MutableStateFlow<LunchFeedback?>(null)
    val feedback: StateFlow<LunchFeedback?> = _feedback.asStateFlow()

    private var observeJob: Job? = null
    private var observedPhone: String? = null

    init {
        observeForCurrentSession()
    }

    private fun observeForCurrentSession() {
        viewModelScope.launch {
            sessionManager.userSession.collect { session ->
                val phone = session?.phone
                if (phone.isNullOrBlank() || phone == observedPhone) return@collect
                observedPhone = phone
                observeJob?.cancel()
                _loading.value = true
                observeJob = viewModelScope.launch {
                    launch {
                        lunchRepository.observeLunchSettings(phone).collect {
                            _settings.value = it
                        }
                    }
                    launch {
                        lunchRepository.observeLunchRecords(phone).collect {
                            _records.value = it
                            _loading.value = false
                        }
                    }
                }
            }
        }
    }

    fun clearFeedback() {
        _feedback.value = null
    }

    private suspend fun captureLunchLocation(): LunchLocation {
        if (!permissionHelper.isLocationPermissionGranted()) {
            return LunchLocation.unavailable("Location permission denied")
        }
        val loc = withTimeoutOrNull(8_000L) {
            locationHelper.getCurrentLocation()
        } ?: return LunchLocation.unavailable("Location services disabled or unavailable")

        return LunchLocation(
            status = "CAPTURED",
            latitude = LunchTimeCalculator.roundToSixDecimals(loc.latitude),
            longitude = LunchTimeCalculator.roundToSixDecimals(loc.longitude),
            accuracy = Math.round(loc.accuracy * 10.0) / 10.0
        )
    }

    fun startLunch() {
        if (_acting.value) return
        val hasActive = _records.value.any { it.status == LunchRecordStatus.IN_PROGRESS && it.actualEndTime == null }
        if (hasActive) {
            _feedback.value = LunchFeedback(
                "You already have an active lunch session. End it before starting another.",
                isError = true
            )
            return
        }

        viewModelScope.launch {
            _acting.value = true
            _feedback.value = null
            try {
                val session = sessionManager.userSession.first()
                    ?: run {
                        _feedback.value = LunchFeedback("Session expired. Please log in again.", isError = true)
                        return@launch
                    }
                val location = captureLunchLocation()
                val roleStr = session.role.name
                val result = lunchRepository.startLunch(
                    employeeId = session.phone,
                    actorName = session.name,
                    actorRole = roleStr,
                    schedule = _settings.value,
                    location = location
                )
                result.onSuccess {
                    _feedback.value = if (location.isCaptured) {
                        LunchFeedback("Lunch started with GPS location saved.")
                    } else {
                        LunchFeedback(
                            "Lunch started, but location was unavailable (${location.note ?: "permission denied"}). Time was saved.",
                            isWarning = true
                        )
                    }
                }.onFailure { err ->
                    _feedback.value = LunchFeedback(err.message ?: "Failed to start lunch.", isError = true)
                }
            } finally {
                _acting.value = false
            }
        }
    }

    fun endLunch(activeRecord: LunchRecord) {
        if (_acting.value) return
        viewModelScope.launch {
            _acting.value = true
            _feedback.value = null
            try {
                val session = sessionManager.userSession.first()
                    ?: run {
                        _feedback.value = LunchFeedback("Session expired. Please log in again.", isError = true)
                        return@launch
                    }
                val location = captureLunchLocation()
                val result = lunchRepository.endLunch(
                    record = activeRecord,
                    actorName = session.name,
                    actorRole = session.role.name,
                    location = location
                )
                result.onSuccess {
                    _feedback.value = if (location.isCaptured) {
                        LunchFeedback("Lunch ended and saved with GPS location.")
                    } else {
                        LunchFeedback(
                            "Lunch ended, but location was unavailable (${location.note ?: "permission denied"}). Time was saved.",
                            isWarning = true
                        )
                    }
                }.onFailure { err ->
                    _feedback.value = LunchFeedback(err.message ?: "Failed to end lunch.", isError = true)
                }
            } finally {
                _acting.value = false
            }
        }
    }
}
