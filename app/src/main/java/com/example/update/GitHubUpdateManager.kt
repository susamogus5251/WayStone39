package com.example.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.example.BuildConfig
import com.example.ai.AppNetwork
import com.example.util.DeviceHelpers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale

private const val UPDATE_TAG = "GitHubUpdateManager"

data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val versionCode: Int = 0,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val publishedAt: String,
    val assetCount: Int = 0,
    val primaryAssetSizeBytes: Long = 0L,
    val apkDownloadUrl: String = "",
    val apkAssetName: String = "",
    val apkSizeBytes: Long = 0L,
    val apkSha256: String = "",
    val sourceLabel: String = "Release GitHub",
    val fallbackApkUrls: List<String> = emptyList(),
    val apkParts: List<String> = emptyList(),
    val digestSourceUrl: String = ""
) {
    val hasDirectApk: Boolean
        get() = apkDownloadUrl.isNotBlank() || fallbackApkUrls.isNotEmpty() || apkParts.isNotEmpty()
}

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data class Checking(val progress: Float, val statusMessage: String) : UpdateCheckState
    data class UpToDate(
        val currentVersion: String,
        val latestTag: String,
        val checkedAt: Long,
        val releaseUrl: String,
        val statusNote: String = ""
    ) : UpdateCheckState

    data class UpdateAvailable(
        val currentVersion: String,
        val release: GitHubReleaseInfo,
        val checkedAt: Long
    ) : UpdateCheckState

    data class Error(
        val message: String,
        val checkedAt: Long
    ) : UpdateCheckState
}

sealed interface UpdateInstallState {
    data object Idle : UpdateInstallState
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val statusMessage: String
    ) : UpdateInstallState

    data class NeedsUnknownSourcesPermission(
        val apkFile: File,
        val release: GitHubReleaseInfo
    ) : UpdateInstallState

    data class ReadyToInstall(
        val apkFile: File,
        val release: GitHubReleaseInfo
    ) : UpdateInstallState

    data class Error(
        val message: String,
        val release: GitHubReleaseInfo? = null
    ) : UpdateInstallState
}

object GitHubUpdateManager {
    const val REPO_OWNER = "susamogus5251"
    const val REPO_NAME = "WayStone39"
    const val REPO_URL = "https://github.com/susamogus5251/WayStone39"
    const val RELEASES_PAGE_URL = "https://github.com/susamogus5251/WayStone39/releases"
    const val LATEST_RELEASE_WEB_URL = "https://github.com/susamogus5251/WayStone39/releases/latest"
    const val TAGS_WEB_URL = "https://github.com/susamogus5251/WayStone39/tags"

    private const val API_REPO_INFO =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME"
    private const val API_LATEST_RELEASE =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val API_RELEASES_LIST =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=30"
    private const val API_TAGS_LIST =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/tags?per_page=30"

    private val dottedVersionRegex = Regex(
        """(\d+\.\d+(?:\.\d+)*(?:-(?:alpha|beta|rc|dev|pre|preview|snapshot|m\d+)(?:[0-9_-]+|\.[0-9]+)*)?)""",
        RegexOption.IGNORE_CASE
    )
    private val gradleVersionNameRegex = Regex("""\bversionName\s*=?\s*["']([^"']+)["']""")
    private val gradleVersionCodeRegex = Regex("""\bversionCode\s*=?\s*(\d+)""")
    private val preReleaseSuffixRegex = Regex("""^(alpha|beta|rc|dev|pre|preview|snapshot|m\d+)""", RegexOption.IGNORE_CASE)

    suspend fun checkForUpdates(
        currentVersion: String = BuildConfig.VERSION_NAME,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): UpdateCheckState = withContext(Dispatchers.IO) {
        val checkedAt = System.currentTimeMillis()
        try {
            onProgress(0.12f, "Connessione a GitHub ($REPO_OWNER/$REPO_NAME)...")
            val fetchOutcome = fetchLatestCandidateAcrossAllSources(currentVersion, onProgress)
            val latestResult = fetchOutcome.bestCandidate
            if (latestResult == null) {
                if (fetchOutcome.repoUnreachable404) {
                    return@withContext UpdateCheckState.Error(
                        message = "Repository GitHub non accessibile (HTTP 404). Se è privato, rendilo pubblico o verifica $REPO_URL.",
                        checkedAt = checkedAt
                    )
                }
                onProgress(1.0f, "Controllo completato.")
                return@withContext UpdateCheckState.UpToDate(
                    currentVersion = currentVersion,
                    latestTag = currentVersion,
                    checkedAt = checkedAt,
                    releaseUrl = REPO_URL,
                    statusNote = "Nessuna versione più recente trovata nel repository GitHub oltre alla v$currentVersion."
                )
            }

            val remoteLabel = buildString {
                append("v${latestResult.versionName}")
                if (latestResult.versionCode > 0) append(" (build ${latestResult.versionCode})")
            }
            onProgress(0.88f, "Confronto versione (GitHub $remoteLabel vs v$currentVersion)...")
            delay(80L)
            onProgress(1.0f, "Controllo completato.")

            if (isCandidateNewer(latestResult, currentVersion, currentVersionCode)) {
                UpdateCheckState.UpdateAvailable(
                    currentVersion = currentVersion,
                    release = latestResult,
                    checkedAt = checkedAt
                )
            } else {
                val buildHint = if (latestResult.versionCode > 0) " • build ${latestResult.versionCode}" else ""
                UpdateCheckState.UpToDate(
                    currentVersion = currentVersion,
                    latestTag = latestResult.tagName.ifBlank { "v${latestResult.versionName}" },
                    checkedAt = checkedAt,
                    releaseUrl = latestResult.htmlUrl.ifBlank { REPO_URL },
                    statusNote = "Su GitHub (${latestResult.sourceLabel}): ${latestResult.tagName.ifBlank { "v${latestResult.versionName}" }}$buildHint"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(UPDATE_TAG, "GitHub update check failed", e)
            UpdateCheckState.Error(
                message = e.localizedMessage ?: "Impossibile contattare GitHub per verificare gli aggiornamenti.",
                checkedAt = checkedAt
            )
        }
    }

    private data class FetchOutcome(
        val bestCandidate: GitHubReleaseInfo?,
        val repoUnreachable404: Boolean
    )

    private fun fetchLatestCandidateAcrossAllSources(
        currentVersion: String,
        onProgress: (Float, String) -> Unit
    ): FetchOutcome {
        val candidates = mutableListOf<GitHubReleaseInfo>()
        var apiRateLimited = false
        var sawRepoNotFound404 = false
        var defaultBranchHint: String? = null
        var firstNetworkError: Exception? = null

        // 1. Inspect the original GitHub repository branches FIRST (`main`, `master`, default branch, all repo branches)
        // because updates are pushed and synced directly to the repository!
        onProgress(0.28f, "Controllo repository GitHub ($REPO_OWNER/$REPO_NAME)...")
        val extraBranches = mutableListOf<String>()
        runCatching {
            val repoResp = executeGitHubGet(API_REPO_INFO, currentVersion)
            when (repoResp.first) {
                200 -> {
                    val body = repoResp.second
                    if (!body.isNullOrBlank()) {
                        val branch = JSONObject(body).optString("default_branch", "").trim()
                        if (branch.isNotBlank()) defaultBranchHint = branch
                    }
                    sawRepoNotFound404 = false
                }
                403, 429 -> apiRateLimited = true
                404 -> sawRepoNotFound404 = true
            }
        }
        if (!apiRateLimited) {
            runCatching {
                val branchesResp = executeGitHubGet("$API_REPO_INFO/branches?per_page=10", currentVersion)
                if (branchesResp.first == 200 && !branchesResp.second.isNullOrBlank()) {
                    val arr = JSONArray(branchesResp.second)
                    for (i in 0 until arr.length()) {
                        val bName = arr.optJSONObject(i)?.optString("name", "")?.trim().orEmpty()
                        if (bName.isNotBlank()) extraBranches += bName
                    }
                } else if (branchesResp.first == 403 || branchesResp.first == 429) {
                    apiRateLimited = true
                }
            }
        }

        val branchCandidate = try {
            fetchVersionFromGitHubBranch(
                preferredBranch = defaultBranchHint,
                extraBranches = extraBranches,
                allowTreeApi = !apiRateLimited,
                currentVersion = currentVersion
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (firstNetworkError == null) firstNetworkError = e
            null
        }
        if (branchCandidate != null) {
            candidates += branchCandidate
            sawRepoNotFound404 = false
        }

        // 2. Inspect optional GitHub Releases (/releases list + /releases/latest)
        onProgress(0.56f, "Controllo eventuali pacchetti su GitHub...")
        if (!apiRateLimited) {
            try {
                val listResp = executeGitHubGet(API_RELEASES_LIST, currentVersion)
                when (listResp.first) {
                    200 -> {
                        val body = listResp.second
                        if (!body.isNullOrBlank()) {
                            candidates += parseAllReleasesArray(JSONArray(body))
                        }
                    }
                    403, 429 -> apiRateLimited = true
                    404 -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (firstNetworkError == null) firstNetworkError = e
            }

            try {
                val latestResp = executeGitHubGet(API_LATEST_RELEASE, currentVersion)
                when (latestResp.first) {
                    200 -> {
                        val body = latestResp.second
                        if (!body.isNullOrBlank()) {
                            val obj = JSONObject(body)
                            if (!obj.optBoolean("draft", false)) {
                                val parsed = parseReleaseObject(obj)
                                if (parsed.versionName.isNotBlank()) candidates += parsed
                            }
                        }
                    }
                    403, 429 -> apiRateLimited = true
                    404 -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (firstNetworkError == null) firstNetworkError = e
            }
        }

        // 3. Inspect optional Tags (/tags list)
        onProgress(0.72f, "Controllo tag nel repository...")
        if (!apiRateLimited) {
            try {
                val tagsResp = executeGitHubGet(API_TAGS_LIST, currentVersion)
                when (tagsResp.first) {
                    200 -> {
                        val body = tagsResp.second
                        if (!body.isNullOrBlank()) {
                            candidates += parseAllTagsArray(JSONArray(body))
                        }
                    }
                    403, 429 -> apiRateLimited = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (firstNetworkError == null) firstNetworkError = e
            }
        }

        // 4. Web HTML fallback if GitHub REST API was rate-limited or returned nothing usable
        if (apiRateLimited || candidates.isEmpty()) {
            onProgress(0.80f, "Lettura pagina repository GitHub...")
            try {
                candidates += fetchAllViaGitHubWebFallback(currentVersion)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (firstNetworkError == null) firstNetworkError = e
            }
        }

        if (candidates.isEmpty()) {
            if (firstNetworkError != null) {
                throw firstNetworkError
            }
            // Distinguish genuinely empty repo from private/missing 404 repo
            val webRepoCode = runCatching { executeWebGet(REPO_URL, currentVersion).first }.getOrDefault(0)
            val isUnreachable = webRepoCode == 404 || (sawRepoNotFound404 && webRepoCode !in 200..299)
            return FetchOutcome(bestCandidate = null, repoUnreachable404 = isUnreachable)
        }

        val best = selectBestCandidate(candidates)
        return FetchOutcome(bestCandidate = best, repoUnreachable404 = false)
    }

    private fun fetchVersionFromGitHubBranch(
        preferredBranch: String?,
        extraBranches: List<String> = emptyList(),
        allowTreeApi: Boolean,
        currentVersion: String
    ): GitHubReleaseInfo? {
        val branches = buildList {
            preferredBranch?.takeIf { it.isNotBlank() }?.let { add(it) }
            add("main")
            add("master")
            addAll(extraBranches.filter { it.isNotBlank() })
        }.distinct()
        val foundPerBranch = mutableListOf<GitHubReleaseInfo>()
        for (branch in branches) {
            val gradleKtsUrl = "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/app/build.gradle.kts"
            val gradleUrl = "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/app/build.gradle"
            val versionJsonUrl = "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/version.json"
            val updateJsonUrl = "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/update.json"

            val (ktsCode, ktsBody) = executeRawGet(gradleKtsUrl, currentVersion)
            val gradleParsed = if (ktsCode == 200 && !ktsBody.isNullOrBlank()) {
                parseGradleVersionInfo(ktsBody, branch)
            } else {
                val (groovyCode, groovyBody) = executeRawGet(gradleUrl, currentVersion)
                if (groovyCode == 200 && !groovyBody.isNullOrBlank()) {
                    parseGradleVersionInfo(groovyBody, branch)
                } else null
            }

            val jsonParsed = listOf(versionJsonUrl, updateJsonUrl).firstNotNullOfOrNull { url ->
                val (jCode, jBody) = executeRawGet(url, currentVersion)
                if (jCode == 200 && !jBody.isNullOrBlank()) {
                    parseVersionJsonInfo(jBody, branch)
                } else null
            }

            val base = selectBestCandidate(listOfNotNull(gradleParsed, jsonParsed)) ?: continue

            val fallbackSingleUrls = buildBranchCandidateApkUrls(
                branch = branch,
                versionName = base.versionName,
                existing = listOfNotNull(
                    base.apkDownloadUrl.takeIf { it.isNotBlank() }
                ) + base.fallbackApkUrls
            )

            // Verify declared primary URL; if missing/404, probe repo tree, release URLs, and split parts
            val declaredReachable = if (base.apkDownloadUrl.isNotBlank()) {
                isRemoteBinaryReachable(base.apkDownloadUrl, currentVersion)
            } else {
                false to 0L
            }

            if (declaredReachable.first) {
                val resolvedSize = if (base.apkSizeBytes > 0L) base.apkSizeBytes else declaredReachable.second
                foundPerBranch += base.copy(
                    apkSizeBytes = resolvedSize,
                    fallbackApkUrls = fallbackSingleUrls.filter { it != base.apkDownloadUrl },
                    digestSourceUrl = base.digestSourceUrl.ifBlank { base.apkDownloadUrl }
                )
                continue
            }

            val repoApk = if (allowTreeApi) {
                findApkInRepoTree(branch, base.versionName, currentVersion)
            } else null

            val reachableSingle = if (repoApk != null && isRemoteBinaryReachable(repoApk.first, currentVersion).first) {
                repoApk
            } else {
                probeUrlListReachability(fallbackSingleUrls, currentVersion)
            }

            if (reachableSingle != null) {
                val resolvedSize = if (base.apkSizeBytes > 0L && reachableSingle.first == base.apkDownloadUrl) {
                    base.apkSizeBytes
                } else {
                    reachableSingle.third
                }
                foundPerBranch += base.copy(
                    apkDownloadUrl = reachableSingle.first,
                    apkAssetName = reachableSingle.second,
                    apkSizeBytes = resolvedSize,
                    assetCount = maxOf(base.assetCount, 1),
                    fallbackApkUrls = fallbackSingleUrls.filter { it != reachableSingle.first },
                    digestSourceUrl = base.digestSourceUrl
                )
                continue
            }

            // If single large APK returned 404 (e.g. skipped on push), check if split parts exist on branch
            val firstPart = base.apkParts.firstOrNull()
            val partsReachable = if (!firstPart.isNullOrBlank()) {
                isRemoteBinaryReachable(firstPart, currentVersion).first
            } else false

            if (partsReachable) {
                foundPerBranch += base.copy(
                    apkDownloadUrl = "",
                    apkAssetName = base.apkAssetName.ifBlank { "WayStone39-v${base.versionName}.apk" },
                    assetCount = maxOf(base.assetCount, base.apkParts.size),
                    fallbackApkUrls = fallbackSingleUrls,
                    digestSourceUrl = base.digestSourceUrl
                )
                continue
            }

            foundPerBranch += base.copy(
                apkAssetName = base.apkAssetName.ifBlank { "WayStone39-v${base.versionName}.apk" },
                fallbackApkUrls = fallbackSingleUrls.filter { it != base.apkDownloadUrl }
            )
        }
        return selectBestCandidate(foundPerBranch)
    }

    private fun findApkInRepoTree(
        branch: String,
        targetVersion: String,
        currentVersion: String
    ): Triple<String, String, Long>? {
        val treeUrl = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/git/trees/$branch?recursive=1"
        val (code, body) = runCatching { executeGitHubGet(treeUrl, currentVersion) }.getOrNull() ?: return null
        if (code != 200 || body.isNullOrBlank()) return null
        val treeArr = runCatching { JSONObject(body).optJSONArray("tree") }.getOrNull() ?: return null
        data class TreeApk(val path: String, val name: String, val size: Long, val score: Int)
        val apks = mutableListOf<TreeApk>()
        for (i in 0 until treeArr.length()) {
            val item = treeArr.optJSONObject(i) ?: continue
            if (item.optString("type") != "blob") continue
            val path = item.optString("path").trim()
            if (!path.endsWith(".apk", ignoreCase = true)) continue
            val name = path.substringAfterLast('/')
            val fileVer = extractApkFileVersion(name)
            if (fileVer.isNotBlank() && targetVersion.isNotBlank() &&
                compareVersions(fileVer, targetVersion) != 0
            ) {
                // Skip APKs explicitly tagged with a different version than the target branch version
                continue
            }
            apks += TreeApk(
                path = path,
                name = name,
                size = item.optLong("size", 0L).coerceAtLeast(0L),
                score = scoreApkAssetName(name, targetVersion)
            )
        }
        val best = apks.maxWithOrNull(compareBy<TreeApk> { it.score }.thenBy { it.size }) ?: return null
        val encodedPath = best.path.split('/').joinToString("/") { Uri.encode(it) }
        val rawUrl = "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/$encodedPath"
        return Triple(rawUrl, best.name, best.size)
    }

    private fun buildBranchCandidateApkUrls(
        branch: String,
        versionName: String,
        existing: List<String> = emptyList()
    ): List<String> {
        val cleanVer = normalizeVersionTag(versionName)
        return buildList {
            addAll(existing.filter { it.isNotBlank() })
            if (cleanVer.isNotBlank()) {
                add("https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/releases/WayStone39-v$cleanVer.apk")
                add("https://github.com/$REPO_OWNER/$REPO_NAME/raw/$branch/releases/WayStone39-v$cleanVer.apk")
                add("https://media.githubusercontent.com/media/$REPO_OWNER/$REPO_NAME/$branch/releases/WayStone39-v$cleanVer.apk")
                add("https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/releases/WayStone39-$cleanVer.apk")
                add("https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/WayStone39-v$cleanVer.apk")
                add("https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/.build-outputs/app-debug.apk")
                add("https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/app/build/outputs/apk/debug/app-debug.apk")
                add("https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/releases/WayStone39-latest.apk")
                add("https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/v$cleanVer/WayStone39-v$cleanVer-release.apk")
                add("https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/v$cleanVer/WayStone39-v$cleanVer.apk")
                add("https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/v$cleanVer/WayStone39-latest.apk")
                add("https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest/download/WayStone39-v$cleanVer.apk")
            }
            add("https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/releases/WayStone39-latest.apk")
            add("https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/.build-outputs/app-debug.apk")
            add("https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest/download/WayStone39-latest.apk")
        }.distinct()
    }

    private fun isRemoteBinaryReachable(url: String, currentVersion: String): Pair<Boolean, Long> {
        val headReq = Request.Builder()
            .url(url)
            .head()
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("User-Agent", "WayStone39/$currentVersion (Android)")
            .build()
        val headResult = runCatching {
            AppNetwork.baseClient.newCall(headReq).execute().use { resp ->
                if (resp.code == 405 || resp.code == 501) return@use null
                if (!resp.isSuccessful) return@use false to 0L
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if ("text/html" in contentType) return@use false to 0L
                val size = resp.header("Content-Length")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                true to size
            }
        }.getOrNull()
        if (headResult != null) return headResult

        val rangeReq = Request.Builder()
            .url(url)
            .get()
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Range", "bytes=0-0")
            .header("User-Agent", "WayStone39/$currentVersion (Android)")
            .build()
        return runCatching {
            AppNetwork.baseClient.newCall(rangeReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use false to 0L
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if ("text/html" in contentType) return@use false to 0L
                val totalFromRange = resp.header("Content-Range")
                    ?.substringAfter('/', "")
                    ?.trim()
                    ?.toLongOrNull()
                    ?.coerceAtLeast(0L)
                    ?: 0L
                val size = if (totalFromRange > 0L) {
                    totalFromRange
                } else {
                    resp.header("Content-Length")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                }
                true to size
            }
        }.getOrDefault(false to 0L)
    }

    private fun probeUrlListReachability(
        urls: List<String>,
        currentVersion: String
    ): Triple<String, String, Long>? {
        for (url in urls.distinct()) {
            val (ok, size) = isRemoteBinaryReachable(url, currentVersion)
            if (ok) {
                val fileName = url.substringAfterLast('/').substringBefore('?').ifBlank { "WayStone39.apk" }
                return Triple(url, fileName, size)
            }
        }
        return null
    }

    private fun probeDirectRepoApk(
        branch: String,
        targetVersion: String,
        currentVersion: String
    ): Triple<String, String, Long>? {
        return probeUrlListReachability(
            urls = buildBranchCandidateApkUrls(branch, targetVersion),
            currentVersion = currentVersion
        )
    }

    fun parseGradleVersionInfo(gradleText: String, branch: String = "main"): GitHubReleaseInfo? {
        val versionName = gradleVersionNameRegex.find(gradleText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val versionCode = gradleVersionCodeRegex.find(gradleText)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        if (versionName.isBlank() && versionCode <= 0) return null
        val normVersion = normalizeVersionTag(versionName.ifBlank { versionCode.toString() })
        val displayTag = "v$normVersion"
        return GitHubReleaseInfo(
            tagName = displayTag,
            versionName = normVersion,
            versionCode = versionCode,
            title = "WayStone39 $displayTag ($branch)",
            notes = buildString {
                append("Nuova versione rilevata sul ramo $branch di GitHub")
                if (versionCode > 0) append(" (build $versionCode)")
                append(".")
            },
            htmlUrl = "$REPO_URL/tree/$branch",
            publishedAt = "",
            sourceLabel = "Ramo $branch"
        )
    }

    private fun resolveBranchPathToUrl(rawPathOrUrl: String, branch: String): String {
        val trimmed = rawPathOrUrl.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        val cleanRel = trimmed.trimStart('/').split('/').joinToString("/") { Uri.encode(it) }
        return "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/$cleanRel"
    }

    fun parseVersionJsonInfo(jsonText: String, branch: String = "main"): GitHubReleaseInfo? {
        return try {
            val obj = JSONObject(jsonText)
            val rawVer = obj.optString("versionName", "")
                .ifBlank { obj.optString("version", "") }
                .ifBlank { obj.optString("tagName", "") }
                .trim()
            val verCode = obj.optInt("versionCode", 0)
            if (rawVer.isBlank() && verCode <= 0) return null
            val normVer = normalizeVersionTag(rawVer.ifBlank { verCode.toString() })
            val rawApkUrl = obj.optString("apkUrl", "")
                .ifBlank { obj.optString("downloadUrl", "") }
                .ifBlank { obj.optString("apkDownloadUrl", "") }
                .trim()
            val apkUrl = resolveBranchPathToUrl(rawApkUrl, branch)

            val extraFallbacks = mutableListOf<String>()
            val singleFallback = resolveBranchPathToUrl(obj.optString("apkFallbackUrl", ""), branch)
            if (singleFallback.isNotBlank() && singleFallback != apkUrl) extraFallbacks += singleFallback
            val fallbackArray = obj.optJSONArray("fallbackApkUrls")
            if (fallbackArray != null) {
                for (i in 0 until fallbackArray.length()) {
                    val resolved = resolveBranchPathToUrl(fallbackArray.optString(i, ""), branch)
                    if (resolved.isNotBlank() && resolved != apkUrl) extraFallbacks += resolved
                }
            }

            val partsList = mutableListOf<String>()
            val partsArray = obj.optJSONArray("apkParts")
            if (partsArray != null) {
                for (i in 0 until partsArray.length()) {
                    val resolvedPart = resolveBranchPathToUrl(partsArray.optString(i, ""), branch)
                    if (resolvedPart.isNotBlank()) partsList += resolvedPart
                }
            }

            val releaseUrl = obj.optString("releaseUrl", "")
                .ifBlank { obj.optString("htmlUrl", "") }
                .ifBlank { "$REPO_URL/tree/$branch" }
                .trim()
            val notes = obj.optString("notes", "")
                .ifBlank { obj.optString("changelog", "") }
                .trim()
            val defaultAssetName = apkUrl.substringAfterLast('/').substringBefore('?')
                .ifBlank { "WayStone39-v$normVer.apk" }
            GitHubReleaseInfo(
                tagName = obj.optString("tagName", "").ifBlank { "v$normVer" },
                versionName = normVer,
                versionCode = verCode,
                title = obj.optString("title", "").ifBlank { "Versione $normVer" },
                notes = notes.ifBlank { "Aggiornamento rilevato sul ramo $branch." },
                htmlUrl = releaseUrl,
                publishedAt = obj.optString("publishedAt", ""),
                assetCount = maxOf(if (apkUrl.isNotBlank()) 1 else 0, partsList.size),
                apkDownloadUrl = apkUrl,
                apkAssetName = defaultAssetName,
                apkSizeBytes = obj.optLong("apkSizeBytes", 0L).coerceAtLeast(0L),
                apkSha256 = obj.optString("apkSha256", "").trim().lowercase(),
                sourceLabel = "Ramo $branch",
                fallbackApkUrls = extraFallbacks.distinct(),
                apkParts = partsList,
                digestSourceUrl = apkUrl
            )
        } catch (_: Exception) {
            null
        }
    }

    fun selectBestCandidate(candidates: List<GitHubReleaseInfo>): GitHubReleaseInfo? {
        val valid = candidates.filter { it.versionName.isNotBlank() || it.versionCode > 0 }
        if (valid.isEmpty()) return null

        val best = valid.maxWithOrNull { a, b -> compareCandidates(a, b) } ?: return null
        // Merge direct APK metadata / release notes / versionCode from matching version candidates
        val matchingSameVersion = valid.filter {
            compareVersions(it.versionName, best.versionName) == 0
        }
        val bestApkSource = matchingSameVersion
            .filter { it.hasDirectApk }
            .maxByOrNull { rankApkCandidate(it, best.versionName) }
        val maxVersionCode = matchingSameVersion.maxOfOrNull { it.versionCode } ?: best.versionCode

        val chosenApkUrl = bestApkSource?.apkDownloadUrl?.ifBlank { best.apkDownloadUrl } ?: best.apkDownloadUrl
        val mergedParts = matchingSameVersion.firstOrNull { it.apkParts.isNotEmpty() }?.apkParts ?: best.apkParts
        val mergedFallbackUrls = matchingSameVersion
            .flatMap { cand ->
                listOfNotNull(cand.apkDownloadUrl.takeIf { it.isNotBlank() }) + cand.fallbackApkUrls
            }
            .filter { it.isNotBlank() && it != chosenApkUrl }
            .distinct()
        val chosenApkName = (bestApkSource?.apkAssetName?.ifBlank { best.apkAssetName } ?: best.apkAssetName)
            .ifBlank { if (mergedParts.isNotEmpty() || chosenApkUrl.isNotBlank()) "WayStone39-v${best.versionName}.apk" else "" }
        val chosenApkSize = bestApkSource?.apkSizeBytes?.takeIf { it > 0L } ?: best.apkSizeBytes
        val chosenSha256 = bestApkSource?.apkSha256?.ifBlank { best.apkSha256 } ?: best.apkSha256
        val chosenDigestUrl = bestApkSource?.digestSourceUrl?.ifBlank {
            if (chosenSha256.isNotBlank()) chosenApkUrl else ""
        } ?: best.digestSourceUrl

        return best.copy(
            versionCode = maxOf(best.versionCode, maxVersionCode),
            title = bestApkSource?.title?.ifBlank { best.title } ?: best.title,
            notes = bestApkSource?.notes?.ifBlank { best.notes } ?: best.notes,
            htmlUrl = bestApkSource?.htmlUrl?.ifBlank { best.htmlUrl } ?: best.htmlUrl,
            publishedAt = best.publishedAt.ifBlank { bestApkSource?.publishedAt.orEmpty() },
            sourceLabel = bestApkSource?.sourceLabel?.ifBlank { best.sourceLabel } ?: best.sourceLabel,
            apkDownloadUrl = chosenApkUrl,
            apkAssetName = chosenApkName,
            apkSizeBytes = chosenApkSize,
            apkSha256 = chosenSha256,
            assetCount = maxOf(best.assetCount, bestApkSource?.assetCount ?: 0),
            fallbackApkUrls = mergedFallbackUrls,
            apkParts = mergedParts,
            digestSourceUrl = chosenDigestUrl
        )
    }

    private fun rankApkCandidate(candidate: GitHubReleaseInfo, targetVersion: String): Int {
        var rank = scoreApkAssetName(candidate.apkAssetName, targetVersion)
        if ("/releases/download/" in candidate.apkDownloadUrl) rank += 400
        if (candidate.apkSha256.isNotBlank()) rank += 200
        if (candidate.notes.isNotBlank()) rank += 40
        if (candidate.apkSizeBytes > 0L) rank += 20
        return rank
    }

    private fun compareCandidates(a: GitHubReleaseInfo, b: GitHubReleaseInfo): Int {
        val nameCmp = compareVersions(a.versionName, b.versionName)
        if (nameCmp != 0) return nameCmp
        val apkCmp = a.hasDirectApk.compareTo(b.hasDirectApk)
        if (apkCmp != 0) return apkCmp
        if (a.versionCode != b.versionCode) return a.versionCode.compareTo(b.versionCode)
        return a.publishedAt.compareTo(b.publishedAt)
    }

    fun isCandidateNewer(
        candidate: GitHubReleaseInfo,
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentVersionCode: Int = BuildConfig.VERSION_CODE
    ): Boolean {
        val nameCmp = compareVersions(candidate.versionName, currentVersionName)
        if (nameCmp > 0) return true
        if (nameCmp == 0 && candidate.versionCode > 0 && currentVersionCode > 0) {
            return candidate.versionCode > currentVersionCode
        }
        return false
    }

    private fun executeGitHubGet(url: String, currentVersion: String): Pair<Int, String?> {
        val req = Request.Builder()
            .url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .header("User-Agent", "WayStone39/$currentVersion (Android)")
            .build()
        return AppNetwork.baseClient.newCall(req).execute().use { resp ->
            resp.code to resp.body?.string()
        }
    }

    private fun executeRawGet(url: String, currentVersion: String): Pair<Int, String?> {
        val req = Request.Builder()
            .url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "text/plain, application/json, */*")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .header("User-Agent", "WayStone39/$currentVersion (Android)")
            .build()
        return AppNetwork.baseClient.newCall(req).execute().use { resp ->
            resp.code to resp.body?.string()
        }
    }

    private fun executeWebGet(url: String, currentVersion: String): Triple<Int, String, String?> {
        val req = Request.Builder()
            .url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .header("User-Agent", "WayStone39/$currentVersion (Android)")
            .build()
        return AppNetwork.downloadClient.newCall(req).execute().use { resp ->
            Triple(resp.code, resp.request.url.toString(), resp.body?.string())
        }
    }

    /**
     * Web fallback when GitHub REST API hits unauthenticated IP rate limit (403/429) or returns no entries.
     */
    private fun fetchAllViaGitHubWebFallback(currentVersion: String): List<GitHubReleaseInfo> {
        val found = mutableListOf<GitHubReleaseInfo>()

        val (code, finalUrl, body) = executeWebGet(LATEST_RELEASE_WEB_URL, currentVersion)
        if (code in 200..299) {
            val tagFromRedirect = extractTagFromReleaseUrl(finalUrl)
            if (tagFromRedirect.isNotBlank()) {
                val expandedAssetsUrl = "$REPO_URL/releases/expanded_assets/$tagFromRedirect"
                val (_, _, assetsHtml) = runCatching {
                    executeWebGet(expandedAssetsUrl, currentVersion)
                }.getOrElse { Triple(0, "", null) }
                val combinedHtml = listOfNotNull(body, assetsHtml).joinToString("\n")
                found += parseReleaseHtmlFallback(
                    tagName = tagFromRedirect,
                    releaseUrl = finalUrl,
                    html = combinedHtml
                )
            } else if (!body.isNullOrBlank()) {
                parseTagsHtmlFallback(body)?.let { found += it }
            }
        }

        val (releasesCode, _, releasesBody) = executeWebGet(RELEASES_PAGE_URL, currentVersion)
        if (releasesCode in 200..299 && !releasesBody.isNullOrBlank()) {
            parseTagsHtmlFallback(releasesBody)?.let { topTag ->
                val expandedUrl = "$REPO_URL/releases/expanded_assets/${topTag.tagName}"
                val (_, _, assetsHtml) = runCatching {
                    executeWebGet(expandedUrl, currentVersion)
                }.getOrElse { Triple(0, "", null) }
                found += parseReleaseHtmlFallback(
                    tagName = topTag.tagName,
                    releaseUrl = topTag.htmlUrl,
                    html = listOfNotNull(releasesBody, assetsHtml).joinToString("\n")
                )
            }
        }

        val (tagsCode, _, tagsBody) = executeWebGet(TAGS_WEB_URL, currentVersion)
        if (tagsCode in 200..299 && !tagsBody.isNullOrBlank()) {
            parseTagsHtmlFallback(tagsBody)?.let { found += it }
        }
        return found
    }

    fun extractTagFromReleaseUrl(url: String): String {
        val marker = "/releases/tag/"
        val idx = url.indexOf(marker)
        if (idx < 0) return ""
        return url.substring(idx + marker.length)
            .substringBefore('?')
            .substringBefore('#')
            .substringBefore('/')
            .trim()
    }

    fun parseReleaseHtmlFallback(
        tagName: String,
        releaseUrl: String,
        html: String
    ): GitHubReleaseInfo {
        val apkRegex = Regex(
            """href=["']([^"']*?/$REPO_OWNER/$REPO_NAME/releases/download/[^"']+\.apk(?:\?[^"']*)?)["']""",
            RegexOption.IGNORE_CASE
        )
        val candidates = apkRegex.findAll(html).map { match ->
            val rawPath = match.groupValues[1]
            val fullUrl = if (rawPath.startsWith("http", ignoreCase = true)) {
                rawPath
            } else {
                "https://github.com$rawPath"
            }
            val fileName = fullUrl.substringAfterLast('/').substringBefore('?')
            fullUrl to fileName
        }.toList()

        val bestApk = candidates.maxByOrNull { (_, name) -> scoreApkAssetName(name, tagName) }
        val resolvedVersion = extractBestVersionFromCandidates(
            tagName,
            bestApk?.second.orEmpty()
        )
        return GitHubReleaseInfo(
            tagName = tagName,
            versionName = resolvedVersion,
            title = "Versione $tagName",
            notes = "",
            htmlUrl = releaseUrl.ifBlank { "$REPO_URL/releases/tag/$tagName" },
            publishedAt = "",
            assetCount = candidates.size,
            apkDownloadUrl = bestApk?.first.orEmpty(),
            apkAssetName = bestApk?.second.orEmpty(),
            sourceLabel = "Release GitHub"
        )
    }

    fun parseTagsHtmlFallback(html: String): GitHubReleaseInfo? {
        val patterns = listOf(
            Regex("""/$REPO_OWNER/$REPO_NAME/releases/tag/([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE),
            Regex("""/$REPO_OWNER/$REPO_NAME/tree/([vV]?\d+(?:\.\d+)+[A-Za-z0-9._-]*)""", RegexOption.IGNORE_CASE),
            Regex("""/$REPO_OWNER/$REPO_NAME/archive/refs/tags/([A-Za-z0-9._-]+?)\.(?:zip|tar\.gz)""", RegexOption.IGNORE_CASE)
        )
        val tags = patterns.flatMap { rx ->
            rx.findAll(html).map { it.groupValues[1].trim() }.toList()
        }
            .filter { it.isNotBlank() && stripBrandDigits(it).any(Char::isDigit) }
            .distinct()
        if (tags.isEmpty()) return null
        val bestTag = tags.maxWithOrNull { a, b ->
            compareVersions(normalizeVersionTag(a), normalizeVersionTag(b))
        } ?: return null
        return GitHubReleaseInfo(
            tagName = bestTag,
            versionName = normalizeVersionTag(bestTag),
            title = "Versione $bestTag",
            notes = "Tag pubblicato su GitHub.",
            htmlUrl = "$REPO_URL/releases/tag/$bestTag",
            publishedAt = "",
            sourceLabel = "Tag GitHub"
        )
    }

    private fun parseAllReleasesArray(arr: JSONArray): List<GitHubReleaseInfo> {
        val candidates = mutableListOf<GitHubReleaseInfo>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false)) continue
            val info = parseReleaseObject(obj)
            if (info.versionName.isNotBlank()) {
                candidates += info
            }
        }
        return candidates
    }

    fun parseReleasesArray(arr: JSONArray): GitHubReleaseInfo? {
        return selectBestCandidate(parseAllReleasesArray(arr))
    }

    private fun parseAllTagsArray(arr: JSONArray): List<GitHubReleaseInfo> {
        val candidates = mutableListOf<GitHubReleaseInfo>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val tagName = obj.optString("name", "").trim()
            if (tagName.isNotBlank()) {
                val versionName = normalizeVersionTag(tagName)
                if (stripBrandDigits(versionName).any(Char::isDigit)) {
                    candidates += GitHubReleaseInfo(
                        tagName = tagName,
                        versionName = versionName,
                        title = "Versione $tagName",
                        notes = "Tag pubblicato su GitHub.",
                        htmlUrl = "$REPO_URL/releases/tag/$tagName",
                        publishedAt = "",
                        sourceLabel = "Tag GitHub"
                    )
                }
            }
        }
        return candidates
    }

    fun parseTagsArray(arr: JSONArray): GitHubReleaseInfo? {
        return parseAllTagsArray(arr).maxWithOrNull { a, b ->
            compareVersions(a.versionName, b.versionName)
        }
    }

    fun parseReleaseObject(obj: JSONObject): GitHubReleaseInfo {
        val tagName = obj.optString("tag_name", "").trim()
        val title = obj.optString("name", "").trim().ifBlank { tagName }
        val notes = obj.optString("body", "").trim()
        val htmlUrl = obj.optString("html_url", "").trim().ifBlank { RELEASES_PAGE_URL }
        val publishedAt = obj.optString("published_at", "").trim()
        val assets = obj.optJSONArray("assets")
        val assetCount = assets?.length() ?: 0
        val primaryAssetSize = if (assets != null && assets.length() > 0) {
            assets.optJSONObject(0)?.optLong("size", 0L) ?: 0L
        } else 0L

        data class ApkCandidate(
            val url: String,
            val name: String,
            val sizeBytes: Long,
            val sha256: String,
            val score: Int
        )

        val apkCandidates = mutableListOf<ApkCandidate>()
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val state = asset.optString("state", "").trim()
                if (state.isNotBlank() && !state.equals("uploaded", ignoreCase = true)) continue
                val assetName = asset.optString("name", "").trim()
                val downloadUrl = asset.optString("browser_download_url", "").trim()
                val contentType = asset.optString("content_type", "").trim()
                if (downloadUrl.isBlank()) continue
                val isApk = assetName.endsWith(".apk", ignoreCase = true) ||
                    contentType.equals("application/vnd.android.package-archive", ignoreCase = true) ||
                    downloadUrl.substringBefore('?').endsWith(".apk", ignoreCase = true)
                if (!isApk) continue
                val rawDigest = asset.optString("digest", "").trim()
                val sha256 = if (rawDigest.startsWith("sha256:", ignoreCase = true)) {
                    rawDigest.substringAfter(':').trim().lowercase()
                } else {
                    ""
                }
                apkCandidates += ApkCandidate(
                    url = downloadUrl,
                    name = assetName.ifBlank { downloadUrl.substringAfterLast('/').substringBefore('?') },
                    sizeBytes = asset.optLong("size", 0L).coerceAtLeast(0L),
                    sha256 = sha256,
                    score = scoreApkAssetName(assetName)
                )
            }
        }

        val bestApk = apkCandidates.maxWithOrNull(
            compareBy<ApkCandidate> { it.score }.thenBy { it.sizeBytes }
        )

        val resolvedVersion = extractBestVersionFromCandidates(
            tagName,
            title,
            bestApk?.name.orEmpty()
        )
        return GitHubReleaseInfo(
            tagName = tagName.ifBlank { "v$resolvedVersion" },
            versionName = resolvedVersion,
            title = title.ifBlank { "Release $tagName" },
            notes = notes,
            htmlUrl = htmlUrl,
            publishedAt = publishedAt,
            assetCount = assetCount,
            primaryAssetSizeBytes = bestApk?.sizeBytes ?: primaryAssetSize,
            apkDownloadUrl = bestApk?.url.orEmpty(),
            apkAssetName = bestApk?.name.orEmpty(),
            apkSizeBytes = bestApk?.sizeBytes ?: 0L,
            apkSha256 = bestApk?.sha256.orEmpty(),
            sourceLabel = "Release GitHub"
        )
    }

    private fun stripBrandDigits(raw: String): String {
        return raw.replace(Regex("""(?i)waystone\s*39"""), "")
    }

    private fun extractBestVersionFromCandidates(vararg sources: String): String {
        for (src in sources) {
            if (src.isBlank()) continue
            val match = dottedVersionRegex.find(src.trim())
            if (match != null) {
                return match.groupValues[1].trim()
            }
        }
        for (src in sources) {
            val cleaned = stripBrandDigits(src)
            if (cleaned.any(Char::isDigit)) {
                return normalizeVersionTag(cleaned)
            }
        }
        return normalizeVersionTag(sources.firstOrNull { it.isNotBlank() }.orEmpty())
    }

    private fun extractApkFileVersion(name: String): String {
        val cleaned = stripBrandDigits(name)
        return dottedVersionRegex.find(cleaned)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun scoreApkAssetName(name: String, expectedVersion: String = ""): Int {
        val lower = name.lowercase()
        var score = 0
        if (expectedVersion.isNotBlank()) {
            val fileVer = extractApkFileVersion(name)
            if (fileVer.isNotBlank()) {
                score += if (compareVersions(fileVer, expectedVersion) == 0) 300 else -250
            }
        }
        if ("latest" in lower) score += 120
        if ("release" in lower) score += 100
        if ("waystone" in lower) score += 40
        if ("universal" in lower || "arm64" in lower) score += 20
        if ("debug" in lower || "androidtest" in lower) score -= 25
        if ("unsigned" in lower) score -= 50
        return score
    }

    fun updatesDir(context: Context): File =
        File(context.cacheDir, "updates").apply { mkdirs() }

    fun resolveApkCacheFile(context: Context, release: GitHubReleaseInfo): File {
        val cleanVer = normalizeVersionTag(release.versionName).ifBlank { "latest" }
        val safeName = release.apkAssetName
            .substringAfterLast('/')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .takeIf { it.endsWith(".apk", ignoreCase = true) && it.length > 5 }
            ?: "WayStone39-v$cleanVer.apk"
        return File(updatesDir(context), safeName)
    }

    fun isValidApkFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 64 * 1024L) return false
        return runCatching {
            file.inputStream().use { input ->
                val magic = ByteArray(4)
                val read = input.read(magic)
                read == 4 &&
                    magic[0] == 0x50.toByte() &&
                    magic[1] == 0x4B.toByte() &&
                    magic[2] == 0x03.toByte() &&
                    magic[3] == 0x04.toByte()
            }
        }.getOrDefault(false)
    }

    fun isValidApkFile(
        file: File,
        expectedSizeBytes: Long,
        expectedSha256: String
    ): Boolean {
        if (!file.exists() || !file.isFile || file.length() <= 4L) return false
        if (expectedSizeBytes > 0L && file.length() != expectedSizeBytes) return false
        val hasZipMagic = runCatching {
            file.inputStream().use { input ->
                val magic = ByteArray(4)
                val read = input.read(magic)
                read == 4 &&
                    magic[0] == 0x50.toByte() &&
                    magic[1] == 0x4B.toByte() &&
                    magic[2] == 0x03.toByte() &&
                    magic[3] == 0x04.toByte()
            }
        }.getOrDefault(false)
        if (!hasZipMagic) return false
        val cleanExpected = expectedSha256.trim().lowercase()
        if (cleanExpected.isNotBlank() && !sha256Hex(file).equals(cleanExpected, ignoreCase = true)) {
            return false
        }
        return true
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
    }

    fun inspectDownloadedApkCompatibility(context: Context, apkFile: File): String? {
        if (!isValidApkFile(apkFile)) {
            return "Il file scaricato non è un pacchetto APK valido."
        }
        val pm = context.packageManager
        val archiveInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
        }.getOrNull() ?: return "Pacchetto APK illeggibile o danneggiato."

        if (!archiveInfo.packageName.isNullOrBlank() &&
            archiveInfo.packageName != context.packageName
        ) {
            return "Pacchetto incompatibile (${archiveInfo.packageName})."
        }
        return null
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun buildInstallPermissionIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri()
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun buildInstallApkIntent(context: Context, apkFile: File): Intent {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            clipData = ClipData.newRawUri("WayStone39 APK", apkUri)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_ACTIVITY_NEW_TASK
            )
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        return runCatching {
            context.startActivity(buildInstallApkIntent(context, apkFile))
            true
        }.onFailure { e ->
            Log.w(UPDATE_TAG, "Unable to start Android package installer", e)
        }.getOrDefault(false)
    }

    suspend fun downloadReleaseApk(
        context: Context,
        release: GitHubReleaseInfo,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long, statusMessage: String) -> Unit = { _, _, _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        val targetFile = resolveApkCacheFile(context, release)
        try {
            if (isValidApkFile(targetFile)) {
                val expectedSha = release.apkSha256.trim().lowercase()
                val sizeOk = release.apkSizeBytes <= 0L || targetFile.length() == release.apkSizeBytes
                val shaOk = expectedSha.isBlank() || sha256Hex(targetFile).equals(expectedSha, ignoreCase = true)
                if (sizeOk && shaOk && inspectDownloadedApkCompatibility(context, targetFile) == null) {
                    val len = targetFile.length()
                    onProgress(1f, len, len, "Pacchetto APK già verificato e pronto.")
                    return@withContext Result.success(targetFile)
                }
                targetFile.delete()
            }

            val partTemp = File(updatesDir(context), "${targetFile.name}.part").apply {
                if (exists()) delete()
            }

            val orderedSingleUrls = buildList {
                if (release.apkDownloadUrl.isNotBlank()) add(release.apkDownloadUrl)
                addAll(release.fallbackApkUrls)
                if (release.apkParts.isEmpty() && release.versionName.isNotBlank()) {
                    addAll(buildBranchCandidateApkUrls("main", release.versionName))
                    addAll(buildBranchCandidateApkUrls("master", release.versionName))
                }
            }.filter { it.isNotBlank() }.distinct()

            var lastError: String? = null

            // 1. Try direct APK URL if available
            for (url in orderedSingleUrls) {
                val ok = downloadSingleUrlToTemp(
                    url = url,
                    destPartFile = partTemp,
                    expectedTotalBytes = release.apkSizeBytes,
                    currentVersion = BuildConfig.VERSION_NAME,
                    onProgress = onProgress
                )
                if (ok.isSuccess) {
                    val verifyErr = finalizeVerifiedApk(
                        context = context,
                        tempFile = partTemp,
                        targetFile = targetFile,
                        expectedSha256 = release.apkSha256
                    )
                    if (verifyErr == null) {
                        val size = targetFile.length()
                        onProgress(1f, size, size, "Download completato, avvio installazione...")
                        return@withContext Result.success(targetFile)
                    } else {
                        lastError = verifyErr
                        partTemp.delete()
                    }
                } else {
                    lastError = ok.exceptionOrNull()?.localizedMessage ?: lastError
                    partTemp.delete()
                }
            }

            // 2. Try split APK parts (e.g. GitHub repo releases/parts/WayStone39-vX.apk.p01..)
            val partsUrls = release.apkParts.ifEmpty {
                discoverRepoPartUrls(release.versionName, BuildConfig.VERSION_NAME)
            }
            if (partsUrls.isNotEmpty()) {
                val partsRes = downloadSplitPartsToTemp(
                    partUrls = partsUrls,
                    destPartFile = partTemp,
                    expectedTotalBytes = release.apkSizeBytes,
                    currentVersion = BuildConfig.VERSION_NAME,
                    onProgress = onProgress
                )
                if (partsRes.isSuccess) {
                    val verifyErr = finalizeVerifiedApk(
                        context = context,
                        tempFile = partTemp,
                        targetFile = targetFile,
                        expectedSha256 = release.apkSha256
                    )
                    if (verifyErr == null) {
                        val size = targetFile.length()
                        onProgress(1f, size, size, "Download completato, avvio installazione...")
                        return@withContext Result.success(targetFile)
                    } else {
                        lastError = verifyErr
                        partTemp.delete()
                    }
                } else {
                    lastError = partsRes.exceptionOrNull()?.localizedMessage ?: lastError
                    partTemp.delete()
                }
            }

            // 3. Final fallback probe on repo branches if not already checked
            if (release.apkParts.isNotEmpty() && release.versionName.isNotBlank()) {
                val branchProbes = (buildBranchCandidateApkUrls("main", release.versionName) +
                    buildBranchCandidateApkUrls("master", release.versionName))
                    .filter { it !in orderedSingleUrls }
                    .distinct()
                for (url in branchProbes) {
                    val ok = downloadSingleUrlToTemp(
                        url = url,
                        destPartFile = partTemp,
                        expectedTotalBytes = release.apkSizeBytes,
                        currentVersion = BuildConfig.VERSION_NAME,
                        onProgress = onProgress
                    )
                    if (ok.isSuccess) {
                        val verifyErr = finalizeVerifiedApk(
                            context = context,
                            tempFile = partTemp,
                            targetFile = targetFile,
                            expectedSha256 = release.apkSha256
                        )
                        if (verifyErr == null) {
                            val size = targetFile.length()
                            onProgress(1f, size, size, "Download completato, avvio installazione...")
                            return@withContext Result.success(targetFile)
                        } else {
                            lastError = verifyErr
                            partTemp.delete()
                        }
                    } else {
                        partTemp.delete()
                    }
                }
            }

            Result.failure(
                IllegalStateException(
                    lastError?.takeIf { it.isNotBlank() }
                        ?: "Pacchetto APK non ancora disponibile sul repository per ${release.tagName.ifBlank { "questa versione" }}."
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(UPDATE_TAG, "In-app APK download failed", e)
            Result.failure(e)
        }
    }

    private fun finalizeVerifiedApk(
        context: Context,
        tempFile: File,
        targetFile: File,
        expectedSha256: String
    ): String? {
        if (!isValidApkFile(tempFile)) {
            return "Il file scaricato non è un APK valido."
        }
        val cleanExpected = expectedSha256.trim().lowercase()
        if (cleanExpected.isNotBlank()) {
            val actualSha = sha256Hex(tempFile)
            if (!actualSha.equals(cleanExpected, ignoreCase = true)) {
                return "Verifica integrità SHA-256 fallita sul pacchetto scaricato."
            }
        }
        val compatError = inspectDownloadedApkCompatibility(context, tempFile)
        if (compatError != null) return compatError
        if (targetFile.exists()) targetFile.delete()
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
        return null
    }

    private fun downloadSingleUrlToTemp(
        url: String,
        destPartFile: File,
        expectedTotalBytes: Long,
        currentVersion: String,
        onProgress: (Float, Long, Long, String) -> Unit
    ): Result<File> {
        return runCatching {
            onProgress(0.02f, 0L, expectedTotalBytes, "Connessione per il download APK...")
            val req = Request.Builder()
                .url(url)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("User-Agent", "WayStone39/$currentVersion (Android)")
                .build()
            AppNetwork.downloadClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Download HTTP ${resp.code}")
                }
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if ("text/html" in contentType) {
                    error("Risposta HTML ricevuta al posto del file APK")
                }
                val body = resp.body ?: error("Risposta vuota dal server")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: expectedTotalBytes
                var downloaded = 0L
                val buf = ByteArray(32 * 1024)
                var lastReportBytes = 0L
                FileOutputStream(destPartFile).use { out ->
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            downloaded += read
                            if (downloaded - lastReportBytes >= 131_072L) {
                                lastReportBytes = downloaded
                                val pct = if (totalBytes > 0L) {
                                    (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0.02f, 0.98f)
                                } else 0.35f
                                onProgress(pct, downloaded, totalBytes, "Download aggiornamento in corso...")
                            }
                        }
                    }
                }
                val finalTotal = if (totalBytes > 0L) totalBytes else downloaded
                onProgress(0.98f, downloaded, finalTotal, "Verifica pacchetto APK...")
                destPartFile
            }
        }
    }

    private fun discoverRepoPartUrls(versionName: String, currentVersion: String): List<String> {
        val cleanVer = normalizeVersionTag(versionName)
        if (cleanVer.isBlank()) return emptyList()
        for (branch in listOf("main", "master")) {
            val parts = mutableListOf<String>()
            for (idx in 1..15) {
                val partUrl = "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/releases/parts/WayStone39-v$cleanVer.apk.p%02d".format(Locale.US, idx)
                val (ok, _) = isRemoteBinaryReachable(partUrl, currentVersion)
                if (!ok) break
                parts += partUrl
            }
            if (parts.isNotEmpty()) return parts
        }
        return emptyList()
    }

    private fun downloadSplitPartsToTemp(
        partUrls: List<String>,
        destPartFile: File,
        expectedTotalBytes: Long,
        currentVersion: String,
        onProgress: (Float, Long, Long, String) -> Unit
    ): Result<File> {
        return runCatching {
            var downloaded = 0L
            var lastReportBytes = 0L
            val buf = ByteArray(32 * 1024)
            FileOutputStream(destPartFile).use { out ->
                partUrls.forEachIndexed { idx, partUrl ->
                    val partNum = idx + 1
                    val req = Request.Builder()
                        .url(partUrl)
                        .cacheControl(CacheControl.FORCE_NETWORK)
                        .header("User-Agent", "WayStone39/$currentVersion (Android)")
                        .build()
                    AppNetwork.downloadClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            error("Parte $partNum/${partUrls.size} non trovata (HTTP ${resp.code})")
                        }
                        val contentType = resp.header("Content-Type").orEmpty().lowercase()
                        if ("text/html" in contentType) {
                            error("Parte $partNum non valida (HTML)")
                        }
                        val body = resp.body ?: error("Corpo vuoto su parte $partNum")
                        body.byteStream().use { input ->
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                                downloaded += read
                                if (downloaded - lastReportBytes >= 131_072L) {
                                    lastReportBytes = downloaded
                                    val pct = if (expectedTotalBytes > 0L) {
                                        (downloaded.toFloat() / expectedTotalBytes.toFloat()).coerceIn(0.02f, 0.98f)
                                    } else {
                                        ((idx.toFloat() + 0.5f) / partUrls.size.toFloat()).coerceIn(0.05f, 0.98f)
                                    }
                                    onProgress(
                                        pct,
                                        downloaded,
                                        expectedTotalBytes,
                                        "Download pacchetto (parte $partNum/${partUrls.size})..."
                                    )
                                }
                            }
                        }
                    }
                }
            }
            val finalTotal = if (expectedTotalBytes > 0L) expectedTotalBytes else downloaded
            onProgress(0.98f, downloaded, finalTotal, "Verifica pacchetto APK...")
            destPartFile
        }
    }

    fun openReleaseInBrowser(context: Context, release: GitHubReleaseInfo? = null): Boolean {
        val targetUrl = release?.htmlUrl?.takeIf { it.isNotBlank() } ?: RELEASES_PAGE_URL
        return runCatching { DeviceHelpers.openUrl(context, targetUrl) }.isSuccess
    }

    fun cleanupStaleDownloadedApks(
        context: Context,
        currentVersion: String = BuildConfig.VERSION_NAME
    ) {
        val dir = File(context.cacheDir, "updates")
        if (!dir.exists() || !dir.isDirectory) return
        runCatching {
            dir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".part") || file.name.endsWith(".apk", ignoreCase = true)) {
                    val extractedVer = normalizeVersionTag(file.nameWithoutExtension)
                    if (file.name.endsWith(".part") ||
                        extractedVer.isBlank() ||
                        compareVersions(extractedVer, currentVersion) <= 0
                    ) {
                        file.delete()
                    }
                }
            }
            if (dir.listFiles().isNullOrEmpty()) {
                dir.delete()
            }
        }
    }

    fun normalizeVersionTag(raw: String): String {
        val trimmed = raw.trim()
        val match = dottedVersionRegex.find(trimmed)
        if (match != null) {
            return match.groupValues[1].trim()
        }
        return trimmed
            .removePrefix("v")
            .removePrefix("V")
            .trim()
    }

    /**
     * Compares two version strings (e.g. "1.2.0" vs "1.0").
     * Returns > 0 if candidate > current, 0 if equal, < 0 if candidate < current.
     */
    fun compareVersions(candidate: String, current: String): Int {
        val normA = normalizeVersionTag(candidate)
        val normB = normalizeVersionTag(current)
        if (normA.isBlank()) return -1
        if (normB.isBlank()) return 1

        val aCore = normA.substringBefore('-').substringBefore('+')
        val bCore = normB.substringBefore('-').substringBefore('+')
        val aParts = aCore.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val bParts = bCore.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(aParts.size, bParts.size)
        for (i in 0 until maxLen) {
            val av = aParts.getOrElse(i) { 0 }
            val bv = bParts.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        val aSuffix = if (normA.contains('-')) normA.substringAfter('-') else ""
        val bSuffix = if (normB.contains('-')) normB.substringAfter('-') else ""
        val aPre = aSuffix.isNotBlank() && preReleaseSuffixRegex.containsMatchIn(aSuffix)
        val bPre = bSuffix.isNotBlank() && preReleaseSuffixRegex.containsMatchIn(bSuffix)
        return when {
            !aPre && bPre -> 1
            aPre && !bPre -> -1
            aPre && bPre -> aSuffix.compareTo(bSuffix, ignoreCase = true)
            else -> 0
        }
    }
}
