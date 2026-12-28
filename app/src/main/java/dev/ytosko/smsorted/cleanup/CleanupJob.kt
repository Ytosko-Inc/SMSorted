package dev.ytosko.smsorted.cleanup

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import dev.ytosko.smsorted.app
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Looks for used codes about once an hour, using Android's own scheduler. */
class CleanupJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!app.isDefault) return false
        work = app.scope.launch {
            CodeCleanup(app.organizer).run(app.settings.choices.value.cleanupSince, System.currentTimeMillis())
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
