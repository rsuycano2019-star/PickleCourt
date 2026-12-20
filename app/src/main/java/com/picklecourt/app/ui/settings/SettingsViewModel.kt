package com.picklecourt.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.picklecourt.app.data.db.SettingsEntity
import com.picklecourt.app.data.repository.PickleRepository
import com.picklecourt.app.engine.RotationMode
import com.picklecourt.app.util.Haptics
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repo: PickleRepository,
    private val haptics: Haptics
) : ViewModel() {

    val settings: StateFlow<SettingsEntity> = repo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsEntity())

    private fun update(f: (SettingsEntity) -> SettingsEntity) {
        viewModelScope.launch { repo.updateSettings(f) }
    }

    fun setTarget(target: Int) = update { it.copy(targetScore = target) }
    fun setWinByTwo(on: Boolean) = update { it.copy(winByTwo = on) }
    fun setMidpointAlert(on: Boolean) = update { it.copy(midpointAlert = on) }
    fun setHaptics(on: Boolean) = update { it.copy(hapticsEnabled = on) }
    fun setDefaultDoubles(doubles: Boolean) = update { it.copy(defaultDoubles = doubles) }
    fun setDefaultRotation(mode: RotationMode) = update { it.copy(defaultRotation = mode.name) }

    fun testHaptics() {
        haptics.win()
    }

    fun clearHistory() {
        viewModelScope.launch { repo.clearHistory() }
    }

    fun clearQueue() {
        viewModelScope.launch { repo.clearQueue() }
    }
}
