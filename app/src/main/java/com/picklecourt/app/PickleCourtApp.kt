package com.picklecourt.app

import android.app.Application
import com.picklecourt.app.data.db.AppDatabase
import com.picklecourt.app.data.repository.BackupManager
import com.picklecourt.app.data.repository.PickleRepository
import com.picklecourt.app.live.LiveServer
import com.picklecourt.app.util.Haptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PickleCourtApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var repository: PickleRepository
        private set

    lateinit var haptics: Haptics
        private set

    lateinit var backup: BackupManager
        private set

    lateinit var liveServer: LiveServer
        private set

    override fun onCreate() {
        super.onCreate()
        val db = AppDatabase.getInstance(this)
        repository = PickleRepository(db)
        backup = BackupManager(db)
        haptics = Haptics(this)
        liveServer = LiveServer(this, repository, appScope)

        appScope.launch {
            repository.ensureDefaults()
            repository.settings.collect { haptics.enabled = it.hapticsEnabled }
        }
    }
}
