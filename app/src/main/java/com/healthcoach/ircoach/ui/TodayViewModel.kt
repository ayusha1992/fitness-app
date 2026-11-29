package com.healthcoach.ircoach.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.healthcoach.ircoach.MainActivity
import com.healthcoach.ircoach.coach.CoachEngine
import com.healthcoach.ircoach.coach.TodayRepo
import com.healthcoach.ircoach.coach.TodayState
import com.healthcoach.ircoach.data.Settings
import com.healthcoach.ircoach.health.HealthSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TodayViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = TodayRepo(app)
    private val engine = CoachEngine(app)
    private val settings = Settings(app)

    private val _state = MutableStateFlow<TodayState?>(null)
    val state: StateFlow<TodayState?> = _state
    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing
    private val _syncNote = MutableStateFlow<String?>(null)
    val syncNote: StateFlow<String?> = _syncNote

    init {
        reload()
        viewModelScope.launch { MainActivity.refresh.collect { reload() } }
    }

    fun reload() {
        viewModelScope.launch { _state.value = withContext(Dispatchers.IO) { repo.state() } }
    }

    fun addWater(ml: Int) = io { engine.addWaterSilently(ml) }
    fun undoWater() = io { engine.undoWater() }
    fun mood(score: Int) = io { engine.logMood(score) }

    /** Pulls today's data from Health Connect, if the user connected a device. */
    fun syncDevice() {
        if (!settings.deviceSync || _syncing.value) return
        _syncing.value = true
        viewModelScope.launch {
            try {
                val r = withContext(Dispatchers.IO) { HealthSync(getApplication()).syncToday() }
                r.weightKg?.let { kg -> withContext(Dispatchers.IO) { engine.onDeviceWeight(kg) } }
                _syncNote.value = if (r.activity == null) "No device data yet. Check Health Connect permissions." else null
            } catch (e: Exception) {
                _syncNote.value = "Couldn't read device data: ${e.message}"
            } finally {
                _syncing.value = false
                reload()
            }
        }
    }

    private fun io(block: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { block() }
            MainActivity.refresh.tryEmit(Unit)
        }
    }
}
