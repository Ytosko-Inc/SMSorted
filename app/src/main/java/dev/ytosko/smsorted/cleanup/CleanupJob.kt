package dev.ytosko.smsorted.cleanup

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import dev.ytosko.smsorted.app
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Looks for old one-time codes about once an hour, using Android's own scheduler. */
class CleanupJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!app.isDefault) return false
        work = app.scope.launch {
            try {
                // First see what other apps changed, so nothing is judged by what it used to say.
                app.organizer.indexChanges()
                CodeCleanup(app.organizer).run(app.settings.choices.value.cleanupSince, System.currentTimeMillis())
            } catch (_: Exception) {
                ensureActive() // Next time, then. Keeping a code too long harms nobody.
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val ID = 1
        fun update(context: Context, on: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!on) scheduler.cancel(ID)
            else if (scheduler.getPendingJob(ID) == null) {
                scheduler.schedule(
                    JobInfo.Builder(ID, ComponentName(context, CleanupJob::class.java)).setPeriodic(60 * 60 * 1000L).setPersisted(true).build(),
                )
            }
        }
    }
}
