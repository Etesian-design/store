package com.bompotis.etesian.store.install

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.bompotis.etesian.store.StoreApplication
import com.bompotis.etesian.store.ui.AppActions
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Updating apps without being asked: Etesian's own apps by default, the others if the user says so; on Wi-Fi and
 * while charging unless they say otherwise. Android decides whether an update then needs a tap: none on Etesian, and
 * none elsewhere for an app this Store installed; where it does, the question waits in a notification.
 */
object AutoUpdate {
    private const val JOB = 1
    private const val HALF_DAY_MS = 12L * 60 * 60 * 1000

    class Settings(context: Context) {
        private val prefs = context.getSharedPreferences("auto", Context.MODE_PRIVATE)
        var etesian: Boolean
            get() = prefs.getBoolean("etesian", true)
            set(v) { prefs.edit().putBoolean("etesian", v).apply() }
        var others: Boolean
            get() = prefs.getBoolean("others", false)
            set(v) { prefs.edit().putBoolean("others", v).apply() }
        var wifiOnly: Boolean
            get() = prefs.getBoolean("wifi", true)
            set(v) { prefs.edit().putBoolean("wifi", v).apply() }
        var chargingOnly: Boolean
            get() = prefs.getBoolean("charging", true)
            set(v) { prefs.edit().putBoolean("charging", v).apply() }
    }

    /** Whether an app is updated by itself: Etesian's own by one switch, every other app by the other. */
    fun updates(etesianApp: Boolean, etesian: Boolean, others: Boolean): Boolean = if (etesianApp) etesian else others

    /** Sets the schedule the settings ask for, or none when nothing is to be updated by itself. */
    fun schedule(context: Context) {
        val s = Settings(context)
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (!s.etesian && !s.others) {
            jobs.cancel(JOB)
            return
        }
        val want = JobInfo.Builder(JOB, ComponentName(context, AutoUpdateService::class.java))
            .setPeriodic(HALF_DAY_MS)
            .setRequiredNetworkType(if (s.wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
            .setRequiresCharging(s.chargingOnly)
            .setPersisted(true)
            .build()
        val has = jobs.getPendingJob(JOB)
        // Scheduling again restarts the period: only when what is asked changed.
        if (has != null && has.networkType == want.networkType && has.isRequireCharging == want.isRequireCharging) return
        jobs.schedule(want)
    }
}

class AutoUpdateService : JobService() {
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val store = StoreApplication.get(this)
        val s = AutoUpdate.Settings(this)
        job = store.scope.launch {
            try {
                store.repo.refresh(force = true).join()
                val idx = store.repo.index ?: return@launch
                AppActions.updates(this@AutoUpdateService, idx)
                    .filter { AutoUpdate.updates(it.etesian, s.etesian, s.others) }
                    // The Store itself last: its own update ends this run.
                    .sortedBy { it.packageName == packageName }
                    .forEach { store.installer.install(it) }
                var waited = 0
                while (store.installer.working && waited++ < 600) delay(2000)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return true
    }
}
