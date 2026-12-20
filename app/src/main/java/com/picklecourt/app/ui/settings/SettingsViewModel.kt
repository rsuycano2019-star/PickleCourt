package com.picklecourt.app.ui.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.picklecourt.app.data.db.SettingsEntity
import com.picklecourt.app.data.repository.BackupData
import com.picklecourt.app.data.repository.BackupManager
import com.picklecourt.app.data.repository.PickleRepository
import com.picklecourt.app.engine.RotationMode
import com.picklecourt.app.util.Haptics
import com.picklecourt.app.util.HistoryExport
import com.picklecourt.app.util.SaveTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Snackbar message; [uri] set when the saved file can be shared. */
data class SettingsEvent(val message: String, val uri: Uri? = null, val mime: String = "")

class SettingsViewModel(
    private val repo: PickleRepository,
    private val haptics: Haptics,
    private val backup: BackupManager,
    private val appContext: Context
) : ViewModel() {

    val settings: StateFlow<SettingsEntity> = repo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsEntity())

    private val _events = MutableSharedFlow<SettingsEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<SettingsEvent> = _events.asSharedFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** A backup file that was opened and is waiting for Replace / Merge. */
    private val _pendingImport = MutableStateFlow<BackupData?>(null)
    val pendingImport: StateFlow<BackupData?> = _pendingImport.asStateFlow()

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

    // ---------------- Backup ----------------

    fun exportBackup() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val data = backup.export()
                val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
                val name = "PickleCourt_Backup_$stamp.json"
                val result = withContext(Dispatchers.IO) {
                    val json = backup.toJson(data)
                    HistoryExport.save(appContext, name, "application/json", SaveTarget.DOWNLOADS) {
                        it.write(json.toByteArray(Charsets.UTF_8))
                    }
                }
                _events.emit(
                    SettingsEvent(
                        "Backup saved to ${result.location} (${data.players.size} players, ${data.history.size} matches)",
                        result.uri,
                        "application/json"
                    )
                )
            } catch (e: Exception) {
                _events.emit(SettingsEvent("Backup failed: ${e.message ?: "unknown error"}"))
            } finally {
                _busy.value = false
            }
        }
    }

    fun readBackup(uri: Uri) {
        viewModelScope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    val text = appContext.contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readBytes()
                        if (bytes.size > 50_000_000) error("File is too large")
                        String(bytes, Charsets.UTF_8)
                    } ?: error("Couldn't open the file")
                    backup.parse(text)
                }
                _pendingImport.value = data
            } catch (e: Exception) {
                _events.emit(SettingsEvent(e.message ?: "Couldn't read the backup"))
            }
        }
    }

    fun cancelImport() {
        _pendingImport.value = null
    }

    fun applyImport(replace: Boolean) {
        val data = _pendingImport.value ?: return
        _pendingImport.value = null
        viewModelScope.launch {
            _busy.value = true
            try {
                if (replace) {
                    backup.restore(data)
                    _events.emit(
                        SettingsEvent("Backup restored: ${data.players.size} players, ${data.courts.size} courts, ${data.history.size} matches")
                    )
                } else {
                    val r = backup.merge(data)
                    _events.emit(SettingsEvent("Merged: ${r.playersAdded} new players, ${r.matchesAdded} new matches"))
                }
            } catch (e: Exception) {
                _events.emit(SettingsEvent("Import failed: ${e.message ?: "unknown error"}"))
            } finally {
                _busy.value = false
            }
        }
    }
}
