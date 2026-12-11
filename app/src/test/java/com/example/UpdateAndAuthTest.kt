package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import com.example.auth.findActivity
import com.example.data.local.PreferencesRepository
import com.example.data.local.UserPreferences
import com.example.data.local.WayStoneRepository
import com.example.ui.AutoArchiveScheduler
import com.example.update.GitHubUpdateManager
import com.example.update.UpdateSchedulerHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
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
    fun appVersion_isBumpedTo1_4_5_7() {
        assertEquals("1.4.5.7", BuildConfig.VERSION_NAME)
        assertEquals(17, BuildConfig.VERSION_CODE)
    }

    @Test
    fun geminiModels_reserveThinkingModeForSecondAttemptOnly() {
        assertEquals("gemini-3.5-flash", com.example.ai.GEMINI_PRIMARY_MODEL)
        assertEquals("gemini-3.5-flash-lite", com.example.ai.GEMINI_FALLBACK_MODEL)
        assertEquals("MINIMAL", com.example.ai.WayStoneAiService.thinkingLevelForBudget(0))
        assertEquals("LOW", com.example.ai.WayStoneAiService.thinkingLevelForBudget(256))
        assertEquals("MEDIUM", com.example.ai.WayStoneAiService.thinkingLevelForBudget(512))
        assertEquals("HIGH", com.example.ai.WayStoneAiService.thinkingLevelForBudget(1024))

        // Pass-1 label scan & geocoding must disable thinking mode ("MINIMAL")
        val firstPassMode = com.example.ai.WayStoneAiService.AiCallMode.FIRST_PASS_LABEL_SCAN
        assertFalse(firstPassMode.useThinkingMode)
        assertEquals("MINIMAL", firstPassMode.primaryThinkingLevel)
        assertEquals("MINIMAL", firstPassMode.fallbackThinkingLevel)

        val firstPassCfg = com.example.ai.WayStoneAiService.buildGeminiGenerationConfigJson(
            maxOutputTokens = firstPassMode.maxOutputTokens,
            useThinkingMode = firstPassMode.useThinkingMode,
            thinkingLevel = firstPassMode.primaryThinkingLevel
        )
        assertEquals("MINIMAL", firstPassCfg.getJSONObject("thinkingConfig").getString("thinkingLevel"))
        assertEquals("application/json", firstPassCfg.getString("responseMimeType"))
        assertEquals(1024, firstPassCfg.getInt("maxOutputTokens"))

        val geocodeMode = com.example.ai.WayStoneAiService.AiCallMode.GEOCODE_FALLBACK
        assertFalse(geocodeMode.useThinkingMode)
        assertEquals("gemini-3.5-flash-lite", geocodeMode.primaryModel)
        assertEquals("MINIMAL", geocodeMode.primaryThinkingLevel)
        assertEquals("MINIMAL", geocodeMode.fallbackThinkingLevel)

        // Only 2nd-attempt recheck enables active thinking mode, with sufficient token headroom
        val recheckImgMode = com.example.ai.WayStoneAiService.AiCallMode.SECOND_ATTEMPT_RECHECK_IMAGE
        assertTrue(recheckImgMode.useThinkingMode)
        assertEquals("HIGH", recheckImgMode.primaryThinkingLevel)
        assertEquals("MEDIUM", recheckImgMode.fallbackThinkingLevel)
        assertTrue(recheckImgMode.maxOutputTokens >= 4096)

        val recheckImgCfg = com.example.ai.WayStoneAiService.buildGeminiGenerationConfigJson(
            maxOutputTokens = recheckImgMode.maxOutputTokens,
            useThinkingMode = recheckImgMode.useThinkingMode,
            thinkingLevel = recheckImgMode.primaryThinkingLevel
        )
        assertEquals("HIGH", recheckImgCfg.getJSONObject("thinkingConfig").getString("thinkingLevel"))
        assertFalse(recheckImgCfg.has("temperature"))

        val recheckTxtMode = com.example.ai.WayStoneAiService.AiCallMode.SECOND_ATTEMPT_RECHECK_TEXT
        assertTrue(recheckTxtMode.useThinkingMode)
        assertEquals("MEDIUM", recheckTxtMode.primaryThinkingLevel)
        assertTrue(recheckTxtMode.maxOutputTokens >= 2048)

        // HTTP 400 non-key errors should still allow model fallback; auth/key errors fail immediately
        assertTrue(com.example.ai.WayStoneAiService.isNonTransientAiKeyHttpError(401, ""))
        assertTrue(com.example.ai.WayStoneAiService.isNonTransientAiKeyHttpError(403, "Forbidden"))
        assertTrue(com.example.ai.WayStoneAiService.isNonTransientAiKeyHttpError(400, "API key not valid. Please pass a valid API key."))
        assertFalse(com.example.ai.WayStoneAiService.isNonTransientAiKeyHttpError(400, "Invalid JSON payload received. Unknown name thinkingConfig"))
        assertFalse(com.example.ai.WayStoneAiService.isNonTransientAiKeyHttpError(429, "Quota exceeded"))
    }

    @Test
    fun compareVersions_handlesTagsPreReleasesAndPatchSegments() {
        assertEquals("1.2.3", GitHubUpdateManager.normalizeVersionTag("v1.2.3"))
        assertEquals("2.0", GitHubUpdateManager.normalizeVersionTag("V2.0"))
        assertEquals("1.3", GitHubUpdateManager.normalizeVersionTag("WayStone39-v1.3"))
        assertEquals("1.4.2", GitHubUpdateManager.normalizeVersionTag("release-1.4.2"))

        assertTrue(GitHubUpdateManager.compareVersions("v1.5", BuildConfig.VERSION_NAME) > 0)
        assertTrue(GitHubUpdateManager.compareVersions("v1.1.0", "1.0") > 0)
        assertTrue(GitHubUpdateManager.compareVersions("1.0.1", "1.0") > 0)
        assertTrue(GitHubUpdateManager.compareVersions("2.0", "1.9.9") > 0)
        assertEquals(0, GitHubUpdateManager.compareVersions("v1.3.0", "1.3"))
        assertTrue(GitHubUpdateManager.compareVersions("1.0-beta1", "1.0") < 0)
        assertTrue(GitHubUpdateManager.compareVersions("0.9.5", "1.0") < 0)
    }

    @Test
    fun parseReleaseObjectAndArray_selectsHighestNonDraftAndPrefersReleaseApk() {
        val draftRelease = JSONObject(
            """
            {
              "tag_name": "v9.9.9",
              "draft": true,
              "html_url": "https://github.com/susamogus5251/WayStone39/releases/tag/v9.9.9"
            }
            """.trimIndent()
        )
        val olderRelease = JSONObject(
            """
            {
              "tag_name": "v1.2",
              "draft": false,
              "html_url": "https://github.com/susamogus5251/WayStone39/releases/tag/v1.2",
              "assets": []
            }
            """.trimIndent()
        )
        val newerRelease = JSONObject(
            """
            {
              "tag_name": "v1.3",
              "name": "WayStone39 1.3",
              "body": "Nuove funzioni corriere",
              "draft": false,
              "html_url": "https://github.com/susamogus5251/WayStone39/releases/tag/v1.3",
              "assets": [
                {
                  "name": "checksums.txt",
                  "size": 128,
                  "state": "uploaded",
                  "content_type": "text/plain",
                  "browser_download_url": "https://github.com/susamogus5251/WayStone39/releases/download/v1.3/checksums.txt"
                },
                {
                  "name": "app-debug.apk",
                  "size": 9000000,
                  "state": "uploaded",
                  "content_type": "application/vnd.android.package-archive",
                  "browser_download_url": "https://github.com/susamogus5251/WayStone39/releases/download/v1.3/app-debug.apk"
                },
                {
                  "name": "WayStone39-v1.3-release.apk",
                  "size": 14500000,
                  "state": "uploaded",
                  "digest": "sha256:abcdef0123456789",
                  "content_type": "application/vnd.android.package-archive",
                  "browser_download_url": "https://github.com/susamogus5251/WayStone39/releases/download/v1.3/WayStone39-v1.3-release.apk"
                }
              ]
            }
            """.trimIndent()
        )

        val picked = GitHubUpdateManager.parseReleasesArray(
            JSONArray().put(draftRelease).put(olderRelease).put(newerRelease)
        )
        assertNotNull(picked)
        assertEquals("v1.3", picked!!.tagName)
        assertEquals("1.3", picked.versionName)
        assertTrue(picked.hasDirectApk)
        assertEquals("WayStone39-v1.3-release.apk", picked.apkAssetName)
        assertEquals(
            "https://github.com/susamogus5251/WayStone39/releases/download/v1.3/WayStone39-v1.3-release.apk",
            picked.apkDownloadUrl
        )
        assertEquals(14500000L, picked.apkSizeBytes)
        assertEquals("abcdef0123456789", picked.apkSha256)
    }

    @Test
    fun webFallbackParser_extractsTagAndApkFromGitHubReleaseHtml() {
        val tag = GitHubUpdateManager.extractTagFromReleaseUrl(
            "https://github.com/susamogus5251/WayStone39/releases/tag/v1.3.1?foo=bar"
        )
        assertEquals("v1.3.1", tag)

        val html = """
            <div>
              <a href="/susamogus5251/WayStone39/releases/download/v1.3.1/WayStone39-v1.3.1-release.apk">APK</a>
              <a href="/susamogus5251/WayStone39/archive/refs/tags/v1.3.1.zip">Source</a>
            </div>
        """.trimIndent()
        val release = GitHubUpdateManager.parseReleaseHtmlFallback(
            tagName = tag,
            releaseUrl = "https://github.com/susamogus5251/WayStone39/releases/tag/v1.3.1",
            html = html
        )
        assertEquals("1.3.1", release.versionName)
        assertTrue(release.hasDirectApk)
        assertEquals(
            "https://github.com/susamogus5251/WayStone39/releases/download/v1.3.1/WayStone39-v1.3.1-release.apk",
            release.apkDownloadUrl
        )
    }

    @Test
    fun inAppUpdater_manifestDeclaresInstallPermissionAndValidatesApkHelpers() {
        val appContext: Context = RuntimeEnvironment.getApplication()
        @Suppress("DEPRECATION")
        val pkgInfo = appContext.packageManager.getPackageInfo(
            appContext.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val declared = pkgInfo.requestedPermissions?.toList().orEmpty()
        assertTrue(declared.contains(Manifest.permission.REQUEST_INSTALL_PACKAGES))
        assertFalse(declared.contains(Manifest.permission.SYSTEM_ALERT_WINDOW))
        assertFalse(declared.contains(Manifest.permission.FOREGROUND_SERVICE))

        val updatesDir = GitHubUpdateManager.updatesDir(appContext)
        val staleApk = File(updatesDir, "WayStone39-1.0.apk").apply { writeText("stale") }
        val stalePart = File(updatesDir, "WayStone39-1.1.apk.part").apply { writeText("part") }
        assertTrue(staleApk.exists())
        assertTrue(stalePart.exists())

        GitHubUpdateManager.cleanupStaleDownloadedApks(appContext, currentVersion = BuildConfig.VERSION_NAME)
        assertFalse(staleApk.exists())
        assertFalse(stalePart.exists())

        val candidateRelease = GitHubUpdateManager.parseVersionJsonInfo(
            """
            {
              "versionName": "1.5.0",
              "versionCode": 99,
              "apkUrl": "releases/WayStone39-v1.5.0.apk"
            }
            """.trimIndent(),
            branch = "main"
        )!!
        val resolvedApk = GitHubUpdateManager.resolveApkCacheFile(appContext, candidateRelease)
        assertEquals("WayStone39-v1.5.0.apk", resolvedApk.name)
        assertEquals(updatesDir.absolutePath, resolvedApk.parentFile?.absolutePath)

        // Small text file is rejected as invalid APK; >=64KB ZIP magic passes structural check
        resolvedApk.writeText("not-an-apk")
        assertFalse(GitHubUpdateManager.isValidApkFile(resolvedApk))

        val validStub = ByteArray(70 * 1024)
        validStub[0] = 0x50
        validStub[1] = 0x4B
        validStub[2] = 0x03
        validStub[3] = 0x04
        resolvedApk.writeBytes(validStub)
        assertTrue(GitHubUpdateManager.isValidApkFile(resolvedApk))
        assertEquals(64, GitHubUpdateManager.sha256Hex(resolvedApk).length)

        val installIntent = GitHubUpdateManager.buildInstallApkIntent(appContext, resolvedApk)
        assertEquals(android.content.Intent.ACTION_VIEW, installIntent.action)
        assertEquals("application/vnd.android.package-archive", installIntent.type)
        assertEquals("${appContext.packageName}.fileprovider", installIntent.data?.authority)

        val permIntent = GitHubUpdateManager.buildInstallPermissionIntent(appContext)
        assertEquals(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, permIntent.action)

        resolvedApk.delete()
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

    @Test
    fun autoArchiveDefaults_areMidnightAndSchedulerProtectsSameDayWork() {
        val defaults = UserPreferences()
        assertEquals(0, defaults.autoArchiveHour)
        assertEquals(0, defaults.autoArchiveMinute)

        val tenAmToday = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 8, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val eightAmToday = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 8, 8, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // Same-day morning route at 10:00 AM must sleep until next 00:00 AM, never archive immediately
        val daytimeDecision = AutoArchiveScheduler.evaluate(
            nowMillis = tenAmToday,
            lastAutoArchivedDayKey = "",
            autoArchiveHour = 0,
            autoArchiveMinute = 0,
            routeCreatedAt = eightAmToday,
            stopsCount = 4,
            hasDeliveredStops = true,
            latestStopActivityAt = eightAmToday
        )
        assertTrue(daytimeDecision is AutoArchiveScheduler.Decision.SleepUntil)

        // Next day at 00:05 AM with prior-day delivered route should archive immediately
        val fivePastMidnightNextDay = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 9, 0, 5, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val midnightDecision = AutoArchiveScheduler.evaluate(
            nowMillis = fivePastMidnightNextDay,
            lastAutoArchivedDayKey = "",
            autoArchiveHour = 0,
            autoArchiveMinute = 0,
            routeCreatedAt = eightAmToday,
            stopsCount = 4,
            hasDeliveredStops = true,
            latestStopActivityAt = tenAmToday
        )
        assertEquals(AutoArchiveScheduler.Decision.ArchiveNow, midnightDecision)

        // Already archived today -> sleep until next midnight
        val todayKey = WayStoneRepository.dayKeyForTimestamp(fivePastMidnightNextDay)
        val alreadyArchivedDecision = AutoArchiveScheduler.evaluate(
            nowMillis = fivePastMidnightNextDay,
            lastAutoArchivedDayKey = todayKey,
            autoArchiveHour = 0,
            autoArchiveMinute = 0,
            routeCreatedAt = eightAmToday,
            stopsCount = 4,
            hasDeliveredStops = true,
            latestStopActivityAt = tenAmToday
        )
        assertTrue(alreadyArchivedDecision is AutoArchiveScheduler.Decision.SleepUntil)
    }

    @Test
    fun configureAppCheck_andFirebaseAuth_initializeCleanly() {
        val appContext: Context = RuntimeEnvironment.getApplication()
        com.example.ai.configureAppCheck(appContext, null)
        assertNotNull(com.example.auth.safeFirebaseAuth(appContext))
        val webClientId = com.example.auth.resolveWebClientId(appContext)
        assertNotNull(webClientId)
        assertTrue(webClientId!!.endsWith(".apps.googleusercontent.com"))
    }

    @Test
    fun parseGradleAndVersionJson_detectsBranchVersionBumps() {
        val ktsSample = """
            android {
                defaultConfig {
                    applicationId = "com.aistudio.waystone39.k7m2x9"
                    versionCode = 5
                    versionName = "1.4"
                }
            }
        """.trimIndent()
        val ktsInfo = GitHubUpdateManager.parseGradleVersionInfo(ktsSample, branch = "main")
        assertNotNull(ktsInfo)
        assertEquals("1.4", ktsInfo!!.versionName)
        assertEquals(5, ktsInfo.versionCode)
        assertEquals("Ramo main", ktsInfo.sourceLabel)
        assertTrue(GitHubUpdateManager.isCandidateNewer(ktsInfo, "1.3", 4))

        val groovySample = """
            defaultConfig {
                versionCode 6
                versionName '1.4.1'
            }
        """.trimIndent()
        val groovyInfo = GitHubUpdateManager.parseGradleVersionInfo(groovySample, branch = "master")
        assertNotNull(groovyInfo)
        assertEquals("1.4.1", groovyInfo!!.versionName)
        assertEquals(6, groovyInfo.versionCode)

        val jsonSample = """
            {
              "versionName": "1.5",
              "versionCode": 7,
              "apkUrl": "https://github.com/susamogus5251/WayStone39/releases/download/v1.5/WayStone39-v1.5-release.apk",
              "notes": "Hotfix mappe"
            }
        """.trimIndent()
        val jsonInfo = GitHubUpdateManager.parseVersionJsonInfo(jsonSample, branch = "main")
        assertNotNull(jsonInfo)
        assertEquals("1.5", jsonInfo!!.versionName)
        assertEquals(7, jsonInfo.versionCode)
        assertTrue(jsonInfo.hasDirectApk)
        assertTrue(GitHubUpdateManager.isCandidateNewer(jsonInfo, "1.3", 4))
    }

    @Test
    fun selectBestCandidate_prefersHigherBranchOverOlderReleaseAndMergesSameVersionMetadata() {
        val olderRelease = GitHubUpdateManager.parseReleaseObject(
            JSONObject(
                """
                {
                  "tag_name": "v1.2",
                  "name": "WayStone39 1.2",
                  "draft": false,
                  "html_url": "https://github.com/susamogus5251/WayStone39/releases/tag/v1.2",
                  "assets": [
                    {
                      "name": "WayStone39-v1.2-release.apk",
                      "size": 12000000,
                      "state": "uploaded",
                      "content_type": "application/vnd.android.package-archive",
                      "browser_download_url": "https://github.com/susamogus5251/WayStone39/releases/download/v1.2/WayStone39-v1.2-release.apk"
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        val newerBranch = GitHubUpdateManager.parseGradleVersionInfo(
            "versionCode = 5\nversionName = \"1.4\"",
            branch = "main"
        )!!
        val pickedBranch = GitHubUpdateManager.selectBestCandidate(listOf(olderRelease, newerBranch))
        assertNotNull(pickedBranch)
        assertEquals("1.4", pickedBranch!!.versionName)
        assertEquals(5, pickedBranch.versionCode)
        assertTrue(GitHubUpdateManager.isCandidateNewer(pickedBranch, "1.3", 4))

        // When same version exists in both release (with APK + notes) and branch (with versionCode), merge both
        val matchingRelease = GitHubUpdateManager.parseReleaseObject(
            JSONObject(
                """
                {
                  "tag_name": "v1.4",
                  "name": "WayStone39 v1.4",
                  "body": "Changelog ufficiale",
                  "draft": false,
                  "html_url": "https://github.com/susamogus5251/WayStone39/releases/tag/v1.4",
                  "assets": [
                    {
                      "name": "WayStone39-v1.4-release.apk",
                      "size": 14000000,
                      "state": "uploaded",
                      "content_type": "application/vnd.android.package-archive",
                      "browser_download_url": "https://github.com/susamogus5251/WayStone39/releases/download/v1.4/WayStone39-v1.4-release.apk"
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        val merged = GitHubUpdateManager.selectBestCandidate(listOf(newerBranch, matchingRelease))
        assertNotNull(merged)
        assertEquals("1.4", merged!!.versionName)
        assertEquals(5, merged.versionCode)
        assertTrue(merged.hasDirectApk)
        assertEquals("Changelog ufficiale", merged.notes)
        assertEquals("Release GitHub", merged.sourceLabel)
    }

    @Test
    fun versionComparison_handlesVersionCodeBumpNonVersionTagsAndHtmlTreeLinks() {
        // Same versionName, higher versionCode counts as newer
        val buildBump = GitHubUpdateManager.parseGradleVersionInfo(
            "versionCode = 5\nversionName = \"1.3\"",
            branch = "main"
        )!!
        assertTrue(GitHubUpdateManager.isCandidateNewer(buildBump, "1.3", 4))
        assertFalse(GitHubUpdateManager.isCandidateNewer(buildBump, "1.3", 5))

        // Non-prerelease suffix does not downgrade version; prerelease suffix does
        assertEquals(0, GitHubUpdateManager.compareVersions("1.3-release", "1.3"))
        assertTrue(GitHubUpdateManager.compareVersions("1.4-beta1", "1.4") < 0)
        assertTrue(GitHubUpdateManager.compareVersions("1.4-beta1", "1.3") > 0)

        // Tag named "latest" extracts dotted version from title/asset and avoids "WayStone39" false positive
        val latestTagged = GitHubUpdateManager.parseReleaseObject(
            JSONObject(
                """
                {
                  "tag_name": "latest",
                  "name": "WayStone39 Update",
                  "draft": false,
                  "assets": [
                    {
                      "name": "WayStone39-1.4-release.apk",
                      "size": 13000000,
                      "state": "uploaded",
                      "content_type": "application/vnd.android.package-archive",
                      "browser_download_url": "https://github.com/susamogus5251/WayStone39/releases/download/latest/WayStone39-1.4-release.apk"
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        assertEquals("1.4", latestTagged.versionName)
        assertTrue(GitHubUpdateManager.isCandidateNewer(latestTagged, "1.3", 4))

        val htmlWithTreeAndZip = """
            <a href="/susamogus5251/WayStone39/tree/v1.4.2">v1.4.2</a>
            <a href="/susamogus5251/WayStone39/archive/refs/tags/v1.4.0.zip">zip</a>
        """.trimIndent()
        val tagFromHtml = GitHubUpdateManager.parseTagsHtmlFallback(htmlWithTreeAndZip)
        assertNotNull(tagFromHtml)
        assertEquals("1.4.2", tagFromHtml!!.versionName)
    }

    @Test
    fun versionJsonRelativeApkUrl_resolvesAgainstBranchAndMergesReleaseAssets() {
        val relativeJson = """
            {
              "versionName": "1.5",
              "versionCode": 6,
              "apkUrl": "releases/WayStone39-v1.5.apk",
              "apkSizeBytes": 24000000,
              "apkSha256": "deadbeef1234"
            }
        """.trimIndent()
        val parsed = GitHubUpdateManager.parseVersionJsonInfo(relativeJson, branch = "main")
        assertNotNull(parsed)
        assertTrue(parsed!!.hasDirectApk)
        assertEquals(
            "https://raw.githubusercontent.com/susamogus5251/WayStone39/main/releases/WayStone39-v1.5.apk",
            parsed.apkDownloadUrl
        )
        assertEquals("WayStone39-v1.5.apk", parsed.apkAssetName)
        assertEquals(24000000L, parsed.apkSizeBytes)
        assertEquals("deadbeef1234", parsed.apkSha256)

        // When branch version.json has versionCode=6 and a GitHub Release has /releases/download/ APK + sha256,
        // selectBestCandidate should prefer the official release asset download URL while keeping versionCode=6
        val releaseCandidate = GitHubUpdateManager.parseReleaseObject(
            JSONObject(
                """
                {
                  "tag_name": "v1.5",
                  "name": "WayStone39 v1.5",
                  "body": "Release ufficiale con APK firmato",
                  "draft": false,
                  "assets": [
                    {
                      "name": "WayStone39-v1.5.apk",
                      "size": 25000000,
                      "state": "uploaded",
                      "digest": "sha256:cafe1234",
                      "content_type": "application/vnd.android.package-archive",
                      "browser_download_url": "https://github.com/susamogus5251/WayStone39/releases/download/v1.5/WayStone39-v1.5.apk"
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        val merged = GitHubUpdateManager.selectBestCandidate(listOf(parsed, releaseCandidate))!!
        assertEquals(6, merged.versionCode)
        assertEquals(
            "https://github.com/susamogus5251/WayStone39/releases/download/v1.5/WayStone39-v1.5.apk",
            merged.apkDownloadUrl
        )
        assertEquals("cafe1234", merged.apkSha256)

        // Query-parameterized APK URL in GitHub HTML fallback should still be extracted cleanly
        val queryHtml = """
            <a href="/susamogus5251/WayStone39/releases/download/v1.5/WayStone39-v1.5.apk?download=1">Download</a>
        """.trimIndent()
        val htmlParsed = GitHubUpdateManager.parseReleaseHtmlFallback(
            tagName = "v1.5",
            releaseUrl = "https://github.com/susamogus5251/WayStone39/releases/tag/v1.5",
            html = queryHtml
        )
        assertTrue(htmlParsed.hasDirectApk)
        assertEquals("WayStone39-v1.5.apk", htmlParsed.apkAssetName)
    }

    @Test
    fun updateMetadata_reportsVersionDiffSafelyForBrowserDownload() {
        val release = GitHubUpdateManager.parseGradleVersionInfo("versionName = \"2.0.0\"", "main")
        assertNotNull(release)
        assertTrue(GitHubUpdateManager.isCandidateNewer(release!!, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
    }

    @Test
    fun versionJsonWithApkParts_resolvesPartsAndMergesFallbackUrls() {
        val chunkedJson = """
            {
              "versionName": "1.4.2",
              "versionCode": 7,
              "apkUrl": "releases/WayStone39-v1.4.2.apk",
              "apkParts": [
                "releases/parts/WayStone39-v1.4.2.apk.p01",
                "releases/parts/WayStone39-v1.4.2.apk.p02"
              ],
              "apkSizeBytes": 48000000,
              "apkSha256": "abc123def456"
            }
        """.trimIndent()
        val branchInfo = GitHubUpdateManager.parseVersionJsonInfo(chunkedJson, branch = "main")
        assertNotNull(branchInfo)
        assertTrue(branchInfo!!.hasDirectApk)
        assertEquals(2, branchInfo.apkParts.size)
        assertEquals(
            "https://raw.githubusercontent.com/susamogus5251/WayStone39/main/releases/parts/WayStone39-v1.4.2.apk.p01",
            branchInfo.apkParts[0]
        )
        assertEquals(
            "https://raw.githubusercontent.com/susamogus5251/WayStone39/main/releases/parts/WayStone39-v1.4.2.apk.p02",
            branchInfo.apkParts[1]
        )

        val releaseCandidate = GitHubUpdateManager.parseReleaseObject(
            JSONObject(
                """
                {
                  "tag_name": "v1.4.2",
                  "name": "WayStone39 v1.4.2",
                  "draft": false,
                  "assets": [
                    {
                      "name": "WayStone39-v1.4.2.apk",
                      "size": 48000000,
                      "state": "uploaded",
                      "content_type": "application/vnd.android.package-archive",
                      "browser_download_url": "https://github.com/susamogus5251/WayStone39/releases/download/v1.4.2/WayStone39-v1.4.2.apk"
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        val merged = GitHubUpdateManager.selectBestCandidate(listOf(branchInfo, releaseCandidate))!!
        assertEquals(
            "https://github.com/susamogus5251/WayStone39/releases/download/v1.4.2/WayStone39-v1.4.2.apk",
            merged.apkDownloadUrl
        )
        assertTrue(merged.fallbackApkUrls.contains(branchInfo.apkDownloadUrl))
        assertEquals(2, merged.apkParts.size)
    }

    @Test
    fun buildConfig_hasNoBundledDeveloperGeminiApiKey() {
        val fieldNames = BuildConfig::class.java.declaredFields.map { it.name }
        assertFalse(fieldNames.contains("GEMINI_API_KEY"))
        assertFalse(fieldNames.contains("GOOGLE_API_KEY"))
    }

    @Test
    fun personalApiKeySetup_persistsKeyAndSkipPerUserAccount() = runBlocking {
        val appContext: Context = RuntimeEnvironment.getApplication()
        val repo = PreferencesRepository(appContext)
        val uidA = "user_setup_a_${System.nanoTime()}"
        val uidB = "user_setup_b_${System.nanoTime()}"

        assertFalse(repo.observePersonalApiKeySetupDone(uidA).first())
        assertEquals("", repo.observePersonalApiKey(uidA).first())

        // Saving a personal key marks setup done automatically for that UID
        repo.setPersonalApiKey(uidA, "AIzaSyTestUserKey123456789")
        assertTrue(repo.observePersonalApiKeySetupDone(uidA).first())
        assertEquals("AIzaSyTestUserKey123456789", repo.observePersonalApiKey(uidA).first())

        // User B remains isolated and prompts setup until skipped or saved
        assertFalse(repo.observePersonalApiKeySetupDone(uidB).first())
        repo.markPersonalApiKeySetupDone(uidB, true)
        assertTrue(repo.observePersonalApiKeySetupDone(uidB).first())
        assertEquals("", repo.observePersonalApiKey(uidB).first())
    }

    @Test
    fun localAiSession_activatesWithPersonalKeyAndClearsCleanly() = runBlocking {
        val appContext: Context = RuntimeEnvironment.getApplication()
        val repo = PreferencesRepository(appContext)
        repo.clearLocalAiSession()

        val initial = repo.localAiSessionFlow.first()
        assertFalse(initial.isActive)

        val uid = repo.activateLocalAiSession(
            apiKey = "AIzaSyLocalSessionKey987654321",
            accountLabel = "corriere@gmail.com"
        )
        assertTrue(uid.startsWith("local_"))

        val active = repo.localAiSessionFlow.first()
        assertTrue(active.isActive)
        assertEquals(uid, active.uid)
        assertEquals("corriere@gmail.com", active.email)
        assertEquals("corriere", active.displayName)
        assertEquals("AIzaSyLocalSessionKey987654321", repo.observePersonalApiKey(uid).first())
        assertTrue(repo.observePersonalApiKeySetupDone(uid).first())

        repo.clearLocalAiSession()
        val cleared = repo.localAiSessionFlow.first()
        assertFalse(cleared.isActive)
        assertEquals("", cleared.uid)
    }
}
