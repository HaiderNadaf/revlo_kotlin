package com.revlo.app

import android.app.Application
import com.revlo.app.alarm.AlarmGuardService
import com.revlo.app.alarm.AlarmLog
import com.revlo.app.alarm.AlarmRingService
import kotlinx.coroutines.launch
import com.revlo.app.alarm.AlarmScheduler
import com.revlo.app.data.AlarmRepository
import com.revlo.app.data.AuthRepository
import com.revlo.app.data.CloudSync
import com.revlo.app.data.HistoryRepository
import com.revlo.app.data.NetworkMonitor
import com.revlo.app.data.OpenAiClient
import com.revlo.app.data.SettingsStore
import com.revlo.app.data.db.RevloDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class RevloApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        AlarmRingService.ensureChannel(this)
        graph.cloudSync.start()
        AlarmLog.add(this, "process started")
        // Keep the process alive (quiet foreground service) while any alarm is on.
        graph.scope.launch {
            graph.alarmRepository.hasEnabledAlarm.collect { AlarmGuardService.sync(this@RevloApp, it) }
        }
    }
}

/** Hand-wired dependencies — small enough that a DI framework isn't worth it. */
class AppGraph(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val db = RevloDatabase.build(app)
    val settings = SettingsStore(app)
    val network = NetworkMonitor(app)
    val scheduler = AlarmScheduler(app)
    val ai = OpenAiClient()

    val auth = AuthRepository(settings, network, scope)
    private val owner = auth.state.map { if (it.ready) it.userId else null }

    val alarmRepository = AlarmRepository(db.alarms(), db.history(), scheduler, settings, owner, scope)
    val history = HistoryRepository(db.history(), owner, scope)
    val cloudSync = CloudSync(auth, alarmRepository, history, settings, scope)

    /** Alarm id the UI should open a mission for (set by the full-screen intent). */
    val pendingAlarm = MutableStateFlow<String?>(null)
}
