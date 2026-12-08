package com.example

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.example.auth.findActivity
import com.example.data.local.UserPreferences
import com.example.update.GitHubUpdateManager
import com.example.update.UpdateSchedulerHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateAndAuthTest {

    @Test
    fun findActivity_unwrapsNestedContextWrappers() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val wrappedOnce = ContextWrapper(activity)
        val wrappedTwice = ContextWrapper(wrappedOnce)

        assertSame(activity, activity.findActivity())
        assertSame(activity, wrappedOnce.findActivity())
        assertSame(activity, wrappedTwice.findActivity())
    }

    @Test
    fun findActivity_returnsNullForApplicationContext() {
        val appContext: Context = RuntimeEnvironment.getApplication()
        assertNull(appContext.findActivity())
    }

    @Test
    fun compareVersions_handlesTagsPreReleasesAndPatchSegments() {
        assertEquals("1.2.3", GitHubUpdateManager.normalizeVersionTag("v1.2.3"))
        assertEquals("2.0", GitHubUpdateManager.normalizeVersionTag("V2.0"))

        assertTrue(GitHubUpdateManager.compareVersions("v1.1.0", "1.0") > 0)
        assertTrue(GitHubUpdateManager.compareVersions("1.0.1", "1.0") > 0)
        assertTrue(GitHubUpdateManager.compareVersions("2.0", "1.9.9") > 0)
        assertEquals(0, GitHubUpdateManager.compareVersions("v1.0.0", "1.0"))
        assertTrue(GitHubUpdateManager.compareVersions("1.0-beta1", "1.0") < 0)
        assertTrue(GitHubUpdateManager.compareVersions("0.9.5", "1.0") < 0)
    }

    @Test
    fun updateScheduler_respectsFrequencyAndScheduledHour() {
        val baseNow = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 8, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val neverCheckedPrefs = UserPreferences(
            autoUpdateEnabled = true,
            updateFrequencyHours = 24,
            updateCheckHour = 8,
            updateCheckMinute = 0,
            lastUpdateCheckAt = 0L
        )
        assertTrue(UpdateSchedulerHelper.isUpdateCheckDue(neverCheckedPrefs, baseNow))

        val recentlyCheckedPrefs = neverCheckedPrefs.copy(
            lastUpdateCheckAt = baseNow - TimeUnit.HOURS.toMillis(6)
        )
        assertFalse(UpdateSchedulerHelper.isUpdateCheckDue(recentlyCheckedPrefs, baseNow))

        val disabledPrefs = neverCheckedPrefs.copy(autoUpdateEnabled = false)
        assertFalse(UpdateSchedulerHelper.isUpdateCheckDue(disabledPrefs, baseNow))

        val nextRun = UpdateSchedulerHelper.computeNextScheduledRunMillis(neverCheckedPrefs, baseNow)
        assertTrue(nextRun > baseNow)
    }
}
