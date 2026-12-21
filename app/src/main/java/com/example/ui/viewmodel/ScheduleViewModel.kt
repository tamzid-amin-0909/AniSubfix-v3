package com.example.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.ScheduleDay
import com.example.data.model.ServerMode
import com.example.data.remote.NetworkTimeZoneResolver
import com.example.data.remote.RemoteGateResult
import com.example.data.repository.AniLabRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@Immutable
data class ScheduleUiState(
    val days: List<ScheduleDay> = emptyList(),
    val selectedDayIndex: Int = 7, // Today in 15-day window (-7..+7)
    val isLoading: Boolean = true,
    val isSwitchingDay: Boolean = false,
    val errorMessage: String? = null,
    val serverMode: ServerMode = ServerMode.NORMAL
)

class ScheduleViewModel(
    private val repository: AniLabRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ScheduleUiState())
    val uiState: StateFlow<ScheduleUiState> = _uiState.asStateFlow()

    private var switchDayJob: Job? = null

    init {
        viewModelScope.launch {
            var lastUseTestApi: Boolean? = null
            repository.preferencesFlow.collect { prefs ->
                repository.syncInterceptorMode(prefs.serverMode)
                _uiState.update { it.copy(serverMode = prefs.serverMode) }
                if (lastUseTestApi != null && lastUseTestApi != prefs.useTestApi) {
                    loadSchedule()
                }
                lastUseTestApi = prefs.useTestApi
            }
        }
        loadSchedule()
    }

    fun selectDay(index: Int) {
        val currentDays = _uiState.value.days
        val targetDay = currentDays.getOrNull(index)
        val dateIso = targetDay?.dateIso?.takeIf { it.isNotBlank() }
        if (dateIso == null) {
            _uiState.update { it.copy(selectedDayIndex = index, isSwitchingDay = false) }
            return
        }

        switchDayJob?.cancel()
        _uiState.update { it.copy(selectedDayIndex = index, isSwitchingDay = true) }

        switchDayJob = viewModelScope.launch {
            repository.getSchedule(dateIso)
                .onSuccess { response ->
                    val fetchedDay = response.days.firstOrNull { it.dateIso == dateIso }
                        ?: response.days.getOrNull(index)
                    _uiState.update { state ->
                        val updatedDays = if (fetchedDay != null && state.days.size == response.days.size) {
                            state.days.mapIndexed { idx, existing ->
                                if (existing.dateIso == dateIso || idx == index) fetchedDay else existing
                            }
                        } else if (response.days.isNotEmpty()) {
                            response.days
                        } else {
                            state.days
                        }
                        state.copy(
                            days = updatedDays,
                            isSwitchingDay = false
                        )
                    }
                }
                .onFailure {
                    _uiState.update { it.copy(isSwitchingDay = false) }
                }
        }
    }

    fun loadSchedule() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val currentGate = repository.remoteGateState.value
            if (currentGate == null || currentGate is RemoteGateResult.Blocked) {
                val reEvaluated = repository.evaluateStartupGate(forceRefresh = true)
                if (reEvaluated is RemoteGateResult.Blocked) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = reEvaluated.reason
                        )
                    }
                    return@launch
                }
            }
            repository.getSchedule(null)
                .onSuccess { response ->
                    val tz = NetworkTimeZoneResolver.currentTimeZone()
                    val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                        timeZone = tz
                    }.format(Calendar.getInstance(tz).time)
                    val todayIndex = response.days.indexOfFirst { it.dateIso == todayIso }
                        .takeIf { it >= 0 } ?: (response.days.size / 2).coerceAtLeast(0)
                    _uiState.update {
                        it.copy(
                            days = response.days,
                            selectedDayIndex = todayIndex.coerceIn(0, (response.days.size - 1).coerceAtLeast(0)),
                            isLoading = false,
                            errorMessage = null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Failed to load schedule."
                        )
                    }
                }
        }
    }

    fun restoreNormalServerAndReload() {
        viewModelScope.launch {
            repository.setServerMode(ServerMode.NORMAL)
            loadSchedule()
        }
    }
}
