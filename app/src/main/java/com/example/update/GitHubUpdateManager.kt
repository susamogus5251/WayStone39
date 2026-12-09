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
    val sourceLabel: String = "Release GitHub"
) {
    val hasDirectApk: Boolean
        get() = apkDownloadUrl.isNotBlank()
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
                    releaseUrl = RELEASES_PAGE_URL,
                    statusNote = "Nessuna release, tag o versione trovata su GitHub oltre alla v$currentVersion."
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
                    releaseUrl = latestResult.htmlUrl.ifBlank { RELEASES_PAGE_URL },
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

        // 1. Inspect Releases (/releases list + /releases/latest)
        onProgress(0.28f, "Controllo release su GitHub...")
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
                404 -> sawRepoNotFound404 = true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            firstNetworkError = e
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
                404 -> Unit // 404 is normal when repo only has pre-releases, tags, or branch commits
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (firstNetworkError == null) firstNetworkError = e
        }

        // 2. Inspect Tags (/tags list)
        onProgress(0.45f, "Controllo tag su GitHub...")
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

        // 3. Web HTML fallback if GitHub REST API was rate-limited or returned nothing usable
        if (apiRateLimited || candidates.isEmpty()) {
            onProgress(0.58f, "Lettura pagina release/tag GitHub...")
            try {
                candidates += fetchAllViaGitHubWebFallback(currentVersion)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (firstNetworkError == null) firstNetworkError = e
            }
        }

        // 4. Inspect default/main/master branch source (`app/build.gradle.kts`, `version.json`, repo APKs)
        // Always check this because users frequently push new commits without creating a GitHub Release or Tag!
        onProgress(0.72f, "Controllo ramo principale su GitHub...")
        if (!apiRateLimited) {
            runCatching {
                val repoResp = executeGitHubGet(API_REPO_INFO, currentVersion)
                if (repoResp.first == 200 && !repoResp.second.isNullOrBlank()) {
                    val branch = JSONObject(repoResp.second!!).optString("default_branch", "").trim()
                    if (branch.isNotBlank()) defaultBranchHint = branch
                    sawRepoNotFound404 = false
                } else if (repoResp.first == 404) {
                    sawRepoNotFound404 = true
                }
            }
        }

        val branchCandidate = try {
            fetchVersionFromGitHubBranch(
                preferredBranch = defaultBranchHint,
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
        allowTreeApi: Boolean,
        currentVersion: String
    ): GitHubReleaseInfo? {
        val branches = listOfNotNull(preferredBranch?.takeIf { it.isNotBlank() }, "main", "master").distinct()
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

            // If there is no APK yet, check git tree or canonical raw APK paths on the branch
            if (!base.hasDirectApk) {
                val repoApk = if (allowTreeApi) {
                    findApkInRepoTree(branch, base.versionName, currentVersion)
                } else null
                val directApk = repoApk ?: probeDirectRepoApk(branch, base.versionName, currentVersion)
                if (directApk != null) {
                    return base.copy(
                        apkDownloadUrl = directApk.first,
                        apkAssetName = directApk.second,
                        apkSizeBytes = directApk.third,
                        assetCount = maxOf(base.assetCount, 1)
                    )
                }
            }
            return base
        }
        return null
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

    private fun probeDirectRepoApk(
        branch: String,
        targetVersion: String,
        currentVersion: String
    ): Triple<String, String, Long>? {
        val cleanVer = normalizeVersionTag(targetVersion)
        val candidatePaths = buildList {
            if (cleanVer.isNotBlank()) {
                add("releases/WayStone39-v$cleanVer.apk")
                add("releases/WayStone39-$cleanVer.apk")
                add("WayStone39-v$cleanVer.apk")
            }
            add("releases/WayStone39-latest.apk")
            add(".build-outputs/app-debug.apk")
        }
        for (relPath in candidatePaths) {
            val encodedPath = relPath.split('/').joinToString("/") { Uri.encode(it) }
            val rawUrl = "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/$encodedPath"
            val req = Request.Builder()
                .url(rawUrl)
                .head()
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("User-Agent", "WayStone39/$currentVersion (Android)")
                .build()
            val hit = runCatching {
                AppNetwork.baseClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if ("text/html" in contentType) return@use null
                    val size = resp.header("Content-Length")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    Triple(rawUrl, relPath.substringAfterLast('/'), size)
                }
            }.getOrNull()
            if (hit != null) return hit
        }
        return null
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
            val apkUrl = when {
                rawApkUrl.isBlank() -> ""
                rawApkUrl.startsWith("http://", ignoreCase = true) ||
                    rawApkUrl.startsWith("https://", ignoreCase = true) -> rawApkUrl
                else -> {
                    val cleanRel = rawApkUrl.trimStart('/').split('/').joinToString("/") { Uri.encode(it) }
                    "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$branch/$cleanRel"
                }
            }
            val releaseUrl = obj.optString("releaseUrl", "")
                .ifBlank { obj.optString("htmlUrl", "") }
                .ifBlank { "$REPO_URL/tree/$branch" }
                .trim()
            val notes = obj.optString("notes", "")
                .ifBlank { obj.optString("changelog", "") }
                .trim()
            GitHubReleaseInfo(
                tagName = obj.optString("tagName", "").ifBlank { "v$normVer" },
                versionName = normVer,
                versionCode = verCode,
                title = obj.optString("title", "").ifBlank { "Versione $normVer" },
                notes = notes.ifBlank { "Aggiornamento rilevato sul ramo $branch." },
                htmlUrl = releaseUrl,
                publishedAt = obj.optString("publishedAt", ""),
                assetCount = if (apkUrl.isNotBlank()) 1 else 0,
                apkDownloadUrl = apkUrl,
                apkAssetName = apkUrl.substringAfterLast('/').substringBefore('?'),
                apkSizeBytes = obj.optLong("apkSizeBytes", 0L).coerceAtLeast(0L),
                apkSha256 = obj.optString("apkSha256", "").trim().lowercase(),
                sourceLabel = "Ramo $branch"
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
        val chosenApkName = bestApkSource?.apkAssetName?.ifBlank { best.apkAssetName } ?: best.apkAssetName
        val chosenApkSize = if ((bestApkSource?.apkSizeBytes ?: 0L) > 0L) {
            bestApkSource!!.apkSizeBytes
        } else {
            best.apkSizeBytes
        }
        val chosenSha256 = bestApkSource?.apkSha256?.ifBlank { best.apkSha256 } ?: best.apkSha256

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
            assetCount = maxOf(best.assetCount, bestApkSource?.assetCount ?: 0)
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
        val downloadUrl = release.apkDownloadUrl.trim()
        if (downloadUrl.isBlank()) {
            throw IllegalStateException("Nessun file APK allegato a questa release su GitHub.")
        }

        val targetFile = resolveApkCacheFile(context, release)
        if (isValidApkFile(targetFile, release.apkSizeBytes, release.apkSha256)) {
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

        onProgress(0.02f, 0L, release.apkSizeBytes, "Avvio download ${targetFile.name}...")

        val req = Request.Builder()
            .url(downloadUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/octet-stream, application/vnd.android.package-archive, */*")
            .header("User-Agent", "WayStone39/${BuildConfig.VERSION_NAME} (Android)")
            .build()

        AppNetwork.downloadClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Download APK fallito (HTTP ${resp.code}).")
            }
            val body = resp.body ?: throw IllegalStateException("Risposta vuota dal server GitHub.")
            val contentType = resp.header("Content-Type").orEmpty().lowercase()
            if ("text/html" in contentType) {
                throw IllegalStateException("Il link GitHub ha restituito una pagina HTML invece del file APK.")
            }

            val contentLen = body.contentLength()
            val expectedTotal = when {
                contentLen > 0L -> contentLen
                release.apkSizeBytes > 0L -> release.apkSizeBytes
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
                release.apkSizeBytes > 0L -> release.apkSizeBytes
                contentLen > 0L -> contentLen
                else -> 0L
            }
            if (!isValidApkFile(partFile, expectedSizeBytes = finalExpectedSize, expectedSha256 = release.apkSha256)) {
                partFile.delete()
                throw IllegalStateException("File APK scaricato non valido o corrotto.")
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            val finalBytes = targetFile.length()
            onProgress(1f, finalBytes, finalBytes, "Download completato. Avvio installazione...")
            targetFile
        }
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
