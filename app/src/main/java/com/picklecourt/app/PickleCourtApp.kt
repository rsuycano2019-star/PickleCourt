package com.picklecourt.app

import android.app.Application
import com.picklecourt.app.data.db.AppDatabase
import com.picklecourt.app.data.repository.PickleRepository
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

    override fun onCreate() {
        super.onCreate()
        repository = PickleRepository(AppDatabase.getInstance(this))
        haptics = Haptics(this)

        appScope.launch {
            repository.ensureDefaults()
            repository.settings.collect { haptics.enabled = it.hapticsEnabled }
        }
    }
}
