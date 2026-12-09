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
import com.example.auth.findActivity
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
        val release: GitHubReleaseInfo,
        val apkFilePath: String
    ) : UpdateInstallState

    data class ReadyToInstall(
        val release: GitHubReleaseInfo,
        val apkFilePath: String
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
        val chosenApkSize = if ((bestApkSource?.apkSizeBytes ?: 0L) > 0L) {
            bestApkSource!!.apkSizeBytes
        } else {
            best.apkSizeBytes
        }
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

    fun updatesDir(context: Context): File {
        return File(context.cacheDir, "updates").apply { mkdirs() }
    }

    fun resolveApkCacheFile(context: Context, release: GitHubReleaseInfo): File {
        val fallbackName = "WayStone39-${release.versionName.ifBlank { "update" }}.apk"
        val rawName = release.apkAssetName.ifBlank { fallbackName }
        val sanitized = rawName
            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        return File(updatesDir(context), sanitized)
    }

    fun isValidApkFile(
        file: File,
        expectedSizeBytes: Long = 0L,
        expectedSha256: String = ""
    ): Boolean {
        if (!file.exists() || !file.isFile) return false
        val len = file.length()
        if (len < 30L) return false
        if (expectedSizeBytes > 0L && len != expectedSizeBytes) return false

        val header = ByteArray(4)
        val readCount = try {
            file.inputStream().use { it.read(header) }
        } catch (_: Exception) {
            return false
        }
        // APK files are ZIP archives starting with PK\x03\x04
        val hasZipMagic = readCount == 4 &&
            header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()
        if (!hasZipMagic) return false

        if (expectedSha256.isNotBlank()) {
            val actualSha = computeSha256Hex(file)
            if (!actualSha.equals(expectedSha256.trim(), ignoreCase = true)) {
                return false
            }
        }
        return true
    }

    private fun computeSha256Hex(file: File): String {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun downloadReleaseApk(
        context: Context,
        release: GitHubReleaseInfo,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long, statusMessage: String) -> Unit = { _, _, _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        if (!release.hasDirectApk) {
            throw IllegalStateException("Nessun file APK allegato a questa release su GitHub.")
        }

        val targetFile = resolveApkCacheFile(context, release)
        val cachedValid = if (release.apkParts.isNotEmpty() ||
            release.digestSourceUrl.isBlank() ||
            release.digestSourceUrl == release.apkDownloadUrl
        ) {
            isValidApkFile(targetFile, release.apkSizeBytes, release.apkSha256)
        } else {
            isValidApkFile(targetFile)
        }
        if (cachedValid) {
            val cachedSize = targetFile.length()
            onProgress(1f, cachedSize, cachedSize, "APK pronto per l'installazione.")
            return@withContext targetFile
        }

        // Clean older cached update files before downloading the new APK
        updatesDir(context).listFiles()?.forEach { existing ->
            if (existing.absolutePath != targetFile.absolutePath) {
                existing.delete()
            }
        }

        val partFile = File(updatesDir(context), "${targetFile.name}.part")
        if (partFile.exists()) partFile.delete()

        val initialSingleUrls = buildList {
            if (release.apkDownloadUrl.isNotBlank()) add(release.apkDownloadUrl.trim())
            addAll(release.fallbackApkUrls.map { it.trim() }.filter { it.isNotBlank() })
            addAll(buildBranchCandidateApkUrls("main", release.versionName, emptyList()))
        }.distinct()

        var lastHttpErrorCode = 0
        var lastFailureDetail = ""

        onProgress(0.02f, 0L, release.apkSizeBytes, "Avvio download ${targetFile.name}...")

        for (candidateUrl in initialSingleUrls) {
            val enforceDigestForUrl = release.apkSha256.isNotBlank() &&
                (release.digestSourceUrl.isBlank() || candidateUrl == release.digestSourceUrl)
            val attempt = tryDownloadSingleApkUrl(
                url = candidateUrl,
                partFile = partFile,
                expectedDigestSize = if (enforceDigestForUrl) release.apkSizeBytes else 0L,
                expectedSha256 = if (enforceDigestForUrl) release.apkSha256 else "",
                onProgress = onProgress
            )
            when (attempt) {
                is SingleDownloadAttempt.Success -> {
                    val compatIssue = inspectDownloadedApkCompatibility(context, partFile)
                    if (compatIssue != null) {
                        partFile.delete()
                        throw IllegalStateException(compatIssue)
                    }
                    if (targetFile.exists()) targetFile.delete()
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }
                    val finalBytes = targetFile.length()
                    onProgress(1f, finalBytes, finalBytes, "Download completato. Avvio installazione...")
                    return@withContext targetFile
                }
                is SingleDownloadAttempt.Failed -> {
                    partFile.delete()
                    if (attempt.httpCode > 0) lastHttpErrorCode = attempt.httpCode
                    lastFailureDetail = attempt.reason
                    Log.w(UPDATE_TAG, "Candidate APK source failed ($candidateUrl): ${attempt.reason}")
                }
            }
        }

        // Live query GitHub Release asset for matching tag just in case a Release was published after the check
        val liveReleaseUrls = fetchLiveTagReleaseApkUrls(release.tagName, release.versionName)
            .filter { it !in initialSingleUrls }
        for (liveUrl in liveReleaseUrls) {
            val attempt = tryDownloadSingleApkUrl(
                url = liveUrl,
                partFile = partFile,
                expectedDigestSize = 0L,
                expectedSha256 = "",
                onProgress = onProgress
            )
            when (attempt) {
                is SingleDownloadAttempt.Success -> {
                    val compatIssue = inspectDownloadedApkCompatibility(context, partFile)
                    if (compatIssue != null) {
                        partFile.delete()
                        throw IllegalStateException(compatIssue)
                    }
                    if (targetFile.exists()) targetFile.delete()
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }
                    val finalBytes = targetFile.length()
                    onProgress(1f, finalBytes, finalBytes, "Download completato. Avvio installazione...")
                    return@withContext targetFile
                }
                is SingleDownloadAttempt.Failed -> {
                    partFile.delete()
                    if (attempt.httpCode > 0) lastHttpErrorCode = attempt.httpCode
                    lastFailureDetail = attempt.reason
                }
            }
        }

        // Fallback: reassemble split APK chunks (e.g. releases/parts/*.p01..pNN) and verify SHA-256
        if (release.apkParts.isNotEmpty()) {
            val partsOutcome = downloadAndAssembleApkParts(
                parts = release.apkParts,
                partFile = partFile,
                expectedTotalBytes = release.apkSizeBytes,
                expectedSha256 = release.apkSha256,
                onProgress = onProgress
            )
            when (partsOutcome) {
                is SingleDownloadAttempt.Success -> {
                    val compatIssue = inspectDownloadedApkCompatibility(context, partFile)
                    if (compatIssue != null) {
                        partFile.delete()
                        throw IllegalStateException(compatIssue)
                    }
                    if (targetFile.exists()) targetFile.delete()
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }
                    val finalBytes = targetFile.length()
                    onProgress(1f, finalBytes, finalBytes, "Download completato. Avvio installazione...")
                    return@withContext targetFile
                }
                is SingleDownloadAttempt.Failed -> {
                    partFile.delete()
                    if (partsOutcome.httpCode > 0) lastHttpErrorCode = partsOutcome.httpCode
                    lastFailureDetail = partsOutcome.reason
                }
            }
        }

        val httpHint = if (lastHttpErrorCode > 0) "HTTP $lastHttpErrorCode" else lastFailureDetail.ifBlank { "risorsa non trovata" }
        throw IllegalStateException(
            "APK v${release.versionName} non trovato su GitHub ($httpHint). Verifica che releases/WayStone39-v${release.versionName}.apk (o releases/parts/) sia su GitHub oppure apri la pagina Release."
        )
    }

    private sealed interface SingleDownloadAttempt {
        data object Success : SingleDownloadAttempt
        data class Failed(val reason: String, val httpCode: Int = 0) : SingleDownloadAttempt
    }

    private fun tryDownloadSingleApkUrl(
        url: String,
        partFile: File,
        expectedDigestSize: Long,
        expectedSha256: String,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long, statusMessage: String) -> Unit
    ): SingleDownloadAttempt {
        val req = Request.Builder()
            .url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/octet-stream, application/vnd.android.package-archive, */*")
            .header("User-Agent", "WayStone39/${BuildConfig.VERSION_NAME} (Android)")
            .build()

        return try {
            AppNetwork.downloadClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return SingleDownloadAttempt.Failed("HTTP ${resp.code}", resp.code)
                }
                val body = resp.body ?: return SingleDownloadAttempt.Failed("Risposta vuota dal server GitHub.")
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if ("text/html" in contentType) {
                    return SingleDownloadAttempt.Failed("Pagina HTML al posto dell'APK.")
                }

                val contentLen = body.contentLength()
                val expectedTotal = when {
                    contentLen > 0L -> contentLen
                    expectedDigestSize > 0L -> expectedDigestSize
                    else -> -1L
                }

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var downloaded = 0L
                        var lastReportTime = 0L
                        var lastReportedBytes = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportTime >= 90L || downloaded - lastReportedBytes >= 65_536L) {
                                lastReportTime = now
                                lastReportedBytes = downloaded
                                val progress = if (expectedTotal > 0L) {
                                    (downloaded.toFloat() / expectedTotal.toFloat()).coerceIn(0f, 0.98f)
                                } else {
                                    0.5f
                                }
                                onProgress(progress, downloaded, expectedTotal.coerceAtLeast(0L), "Scaricamento APK...")
                            }
                        }
                        output.flush()
                    }
                }

                val finalExpectedSize = when {
                    expectedDigestSize > 0L -> expectedDigestSize
                    contentLen > 0L -> contentLen
                    else -> 0L
                }
                if (!isValidApkFile(partFile, expectedSizeBytes = finalExpectedSize, expectedSha256 = expectedSha256)) {
                    partFile.delete()
                    return SingleDownloadAttempt.Failed("File APK scaricato non valido o corrotto.")
                }
                SingleDownloadAttempt.Success
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SingleDownloadAttempt.Failed(e.localizedMessage ?: "Errore di rete durante il download.")
        }
    }

    private fun downloadAndAssembleApkParts(
        parts: List<String>,
        partFile: File,
        expectedTotalBytes: Long,
        expectedSha256: String,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long, statusMessage: String) -> Unit
    ): SingleDownloadAttempt {
        if (parts.isEmpty()) return SingleDownloadAttempt.Failed("Nessuna parte APK disponibile.")
        if (partFile.exists()) partFile.delete()
        var totalDownloaded = 0L
        var lastReportTime = 0L
        var lastReportedBytes = 0L
        return try {
            FileOutputStream(partFile).use { output ->
                parts.forEachIndexed { index, partUrl ->
                    val req = Request.Builder()
                        .url(partUrl)
                        .cacheControl(CacheControl.FORCE_NETWORK)
                        .header("Accept", "application/octet-stream, */*")
                        .header("User-Agent", "WayStone39/${BuildConfig.VERSION_NAME} (Android)")
                        .build()
                    AppNetwork.downloadClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            return SingleDownloadAttempt.Failed("Parte ${index + 1} HTTP ${resp.code}", resp.code)
                        }
                        val contentType = resp.header("Content-Type").orEmpty().lowercase()
                        if ("text/html" in contentType) {
                            return SingleDownloadAttempt.Failed("Parte ${index + 1} restituita come HTML.")
                        }
                        val body = resp.body ?: return SingleDownloadAttempt.Failed("Parte ${index + 1} vuota.")
                        body.byteStream().use { input ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                totalDownloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastReportTime >= 90L || totalDownloaded - lastReportedBytes >= 65_536L) {
                                    lastReportTime = now
                                    lastReportedBytes = totalDownloaded
                                    val progress = if (expectedTotalBytes > 0L) {
                                        (totalDownloaded.toFloat() / expectedTotalBytes.toFloat()).coerceIn(0f, 0.98f)
                                    } else {
                                        ((index.toFloat() + 0.5f) / parts.size.toFloat()).coerceIn(0f, 0.98f)
                                    }
                                    onProgress(
                                        progress,
                                        totalDownloaded,
                                        expectedTotalBytes.coerceAtLeast(0L),
                                        "Scaricamento pacchetto (${index + 1}/${parts.size})..."
                                    )
                                }
                            }
                        }
                    }
                }
                output.flush()
            }
            if (!isValidApkFile(partFile, expectedSizeBytes = expectedTotalBytes, expectedSha256 = expectedSha256)) {
                partFile.delete()
                return SingleDownloadAttempt.Failed("APK ricostruito dalle parti non valido o SHA-256 non corrispondente.")
            }
            SingleDownloadAttempt.Success
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SingleDownloadAttempt.Failed(e.localizedMessage ?: "Errore scaricamento parti APK.")
        }
    }

    private fun fetchLiveTagReleaseApkUrls(tagName: String, versionName: String): List<String> {
        val candidateTags = listOfNotNull(
            tagName.takeIf { it.isNotBlank() },
            versionName.takeIf { it.isNotBlank() }?.let { "v$it" },
            versionName.takeIf { it.isNotBlank() }
        ).distinct()
        val foundUrls = mutableListOf<String>()
        for (tag in candidateTags) {
            val apiUrl = "$REPO_URL".replace("https://github.com/", "https://api.github.com/repos/") + "/releases/tags/${Uri.encode(tag)}"
            val (code, body) = runCatching { executeGitHubGet(apiUrl, BuildConfig.VERSION_NAME) }.getOrNull() ?: continue
            if (code == 200 && !body.isNullOrBlank()) {
                val parsed = runCatching { parseReleaseObject(JSONObject(body)) }.getOrNull()
                if (parsed != null && parsed.apkDownloadUrl.isNotBlank()) {
                    foundUrls += parsed.apkDownloadUrl
                }
            }
        }
        return foundUrls.distinct()
    }

    fun cleanupStaleDownloadedApks(
        context: Context,
        currentVersion: String = BuildConfig.VERSION_NAME
    ) {
        val dir = File(context.cacheDir, "updates")
        if (!dir.exists() || !dir.isDirectory) return
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".part")) {
                file.delete()
            } else if (file.name.endsWith(".apk", ignoreCase = true)) {
                val extractedVer = normalizeVersionTag(file.nameWithoutExtension)
                if (extractedVer.isNotBlank() && compareVersions(extractedVer, currentVersion) <= 0) {
                    file.delete()
                }
            }
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                context.packageManager.canRequestPackageInstalls()
            } catch (_: Exception) {
                false
            }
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

    @Suppress("DEPRECATION")
    fun inspectDownloadedApkCompatibility(context: Context, apkFile: File): String? {
        if (!apkFile.exists()) return "File APK non trovato."
        val archiveInfo = try {
            context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_META_DATA)
        } catch (_: Exception) {
            null
        } ?: return null // Null in unit-test stubs or when OS defers metadata parsing

        val archivePkg = archiveInfo.packageName.orEmpty()
        if (archivePkg.isNotBlank() && archivePkg != context.packageName) {
            return "L'APK scaricato appartiene al pacchetto $archivePkg invece che a ${context.packageName}."
        }
        val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            archiveInfo.versionCode.toLong()
        }
        val installedCode = try {
            val installedInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                installedInfo.longVersionCode
            } else {
                installedInfo.versionCode.toLong()
            }
        } catch (_: Exception) {
            BuildConfig.VERSION_CODE.toLong()
        }
        if (archiveCode > 0L && installedCode > 0L && archiveCode < installedCode) {
            return "L'APK scaricato ha una build precedente ($archiveCode < $installedCode) e non può sostituire l'app attuale."
        }
        return null
    }

    fun buildInstallApkIntent(context: Context, apkFile: File): Intent {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            clipData = ClipData.newRawUri("WayStone39 Update APK", apkUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context.findActivity() == null) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
        }
    }

    @Suppress("DEPRECATION")
    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists() || !apkFile.isFile) return false
        return try {
            val viewIntent = buildInstallApkIntent(context, apkFile)
            val resolved = context.packageManager.resolveActivity(viewIntent, 0)
            val launchIntent = if (resolved != null) {
                viewIntent
            } else {
                val apkUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
                Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                    data = apkUri
                    clipData = ClipData.newRawUri("WayStone39 Update APK", apkUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context.findActivity() == null) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                }
            }
            val hostActivity = context.findActivity()
            if (hostActivity != null) {
                hostActivity.startActivity(launchIntent)
            } else {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
            }
            true
        } catch (e: Exception) {
            Log.w(UPDATE_TAG, "Unable to launch APK installer", e)
            false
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
