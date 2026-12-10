package com.example.update

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import com.example.data.local.PreferencesRepository
import com.example.data.local.UserPreferences
import com.example.notifications.WayStoneNotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.concurrent.TimeUnit

private const val JOB_TAG = "GitHubUpdateJobService"

class GitHubUpdateJobService : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null
    @Volatile
    private var stoppedBySystem: Boolean = false

    override fun onStartJob(params: JobParameters?): Boolean {
        stoppedBySystem = false
        activeJob?.cancel()
        activeJob = serviceScope.launch {
            var shouldRescheduleOnError = false
            try {
                val prefsRepo = PreferencesRepository(applicationContext)
                val prefs = prefsRepo.preferencesFlow.first()
                if (!prefs.autoUpdateEnabled) {
                    return@launch
                }

                when (val result = GitHubUpdateManager.checkForUpdates()) {
                    is UpdateCheckState.UpdateAvailable -> {
                        prefsRepo.recordUpdateCheckResult(
                            checkedAt = result.checkedAt,
                            latestVersion = result.release.versionName,
                            releaseUrl = result.release.htmlUrl
                        )
                        WayStoneNotificationHelper.showUpdateAvailableNotification(
                            context = applicationContext,
                            versionLabel = result.release.tagName.ifBlank { result.release.versionName },
                            releaseUrl = result.release.htmlUrl
                        )
                    }
                    is UpdateCheckState.UpToDate -> {
                        prefsRepo.recordUpdateCheckResult(
                            checkedAt = result.checkedAt,
                            latestVersion = result.latestTag,
                            releaseUrl = result.releaseUrl
                        )
                    }
                    is UpdateCheckState.Error -> {
                        shouldRescheduleOnError = true
                    }
                    else -> Unit
                }

                val updatedPrefs = prefsRepo.preferencesFlow.first()
                UpdateSchedulerHelper.scheduleUpdateCheck(applicationContext, updatedPrefs)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(JOB_TAG, "Background update check failed", e)
                shouldRescheduleOnError = true
            } finally {
                if (!stoppedBySystem && params != null) {
                    jobFinished(params, shouldRescheduleOnError)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        stoppedBySystem = true
        activeJob?.cancel()
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}

object UpdateSchedulerHelper {
    const val JOB_ID = 3902

    fun computeNextScheduledRunMillis(
        prefs: UserPreferences,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val freqHours = prefs.updateFrequencyHours.coerceIn(1, 720)
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, prefs.updateCheckHour.coerceIn(0, 23))
            set(Calendar.MINUTE, prefs.updateCheckMinute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMillis + 60_000L) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        if (prefs.lastUpdateCheckAt > 0L) {
            val minNextFromLast = prefs.lastUpdateCheckAt + TimeUnit.HOURS.toMillis(freqHours.toLong())
            while (cal.timeInMillis < minNextFromLast) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return cal.timeInMillis
    }

    fun isUpdateCheckDue(
        prefs: UserPreferences,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (!prefs.autoUpdateEnabled) return false
        if (prefs.lastUpdateCheckAt <= 0L) return true
        val freqMillis = TimeUnit.HOURS.toMillis(prefs.updateFrequencyHours.coerceIn(1, 720).toLong())
        if (nowMillis - prefs.lastUpdateCheckAt < freqMillis) return false

        val todayScheduledCal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, prefs.updateCheckHour.coerceIn(0, 23))
            set(Calendar.MINUTE, prefs.updateCheckMinute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return nowMillis >= todayScheduledCal.timeInMillis ||
            (nowMillis - prefs.lastUpdateCheckAt >= freqMillis + TimeUnit.HOURS.toMillis(12))
    }

    fun scheduleUpdateCheck(context: Context, prefs: UserPreferences) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        if (!prefs.autoUpdateEnabled) {
            scheduler.cancel(JOB_ID)
            return
        }
        val now = System.currentTimeMillis()
        val nextRunAt = computeNextScheduledRunMillis(prefs, now)
        val delayMs = (nextRunAt - now).coerceAtLeast(TimeUnit.MINUTES.toMillis(15))
        val windowEndMs = delayMs + TimeUnit.HOURS.toMillis(2)

        val jobInfo = JobInfo.Builder(
            JOB_ID,
            ComponentName(context, GitHubUpdateJobService::class.java)
        )
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setMinimumLatency(delayMs)
            .setOverrideDeadline(windowEndMs)
            .setPersisted(false)
            .build()

        runCatching {
            scheduler.schedule(jobInfo)
        }.onFailure { e ->
            Log.w(JOB_TAG, "Unable to schedule GitHub update check", e)
        }
    }
}
