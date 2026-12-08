package com.example.update

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.example.BuildConfig
import com.example.ai.AppNetwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val publishedAt: String,
    val assetCount: Int = 0,
    val primaryAssetSizeBytes: Long = 0L,
    val apkDownloadUrl: String = "",
    val apkAssetName: String = "",
    val apkSizeBytes: Long = 0L,
    val apkSha256: String = ""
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

    private const val API_LATEST_RELEASE =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val API_RELEASES_LIST =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=15"
    private const val API_TAGS_LIST =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/tags?per_page=15"

    private val dottedVersionRegex = Regex("""(\d+\.\d+(?:\.\d+)*(?:-[A-Za-z0-9._-]+)?)""")

    suspend fun checkForUpdates(
        currentVersion: String = BuildConfig.VERSION_NAME,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): UpdateCheckState = withContext(Dispatchers.IO) {
        val checkedAt = System.currentTimeMillis()
        try {
            onProgress(0.15f, "Connessione a GitHub ($REPO_OWNER/$REPO_NAME)...")
            val latestResult = fetchLatestReleaseOrTag(currentVersion, onProgress)
            if (latestResult == null) {
                onProgress(1.0f, "Controllo completato.")
                return@withContext UpdateCheckState.UpToDate(
                    currentVersion = currentVersion,
                    latestTag = currentVersion,
                    checkedAt = checkedAt,
                    releaseUrl = RELEASES_PAGE_URL,
                    statusNote = "Nessuna release pubblicata su GitHub oltre alla v$currentVersion."
                )
            }

            onProgress(0.85f, "Confronto versione (GitHub ${latestResult.versionName} vs v$currentVersion)...")
            delay(100L)
            onProgress(1.0f, "Controllo completato.")

            val cmp = compareVersions(latestResult.versionName, currentVersion)
            if (cmp > 0) {
                UpdateCheckState.UpdateAvailable(
                    currentVersion = currentVersion,
                    release = latestResult,
                    checkedAt = checkedAt
                )
            } else {
                UpdateCheckState.UpToDate(
                    currentVersion = currentVersion,
                    latestTag = latestResult.tagName,
                    checkedAt = checkedAt,
                    releaseUrl = latestResult.htmlUrl.ifBlank { RELEASES_PAGE_URL }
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

    private suspend fun fetchLatestReleaseOrTag(
        currentVersion: String,
        onProgress: (Float, String) -> Unit
    ): GitHubReleaseInfo? {
        onProgress(0.35f, "Ricerca ultima release su GitHub...")
        val latestResp = executeGitHubGet(API_LATEST_RELEASE, currentVersion)
        val latestBody = latestResp.second
        var bestStable: GitHubReleaseInfo? = null
        if (latestResp.first == 200 && !latestBody.isNullOrBlank()) {
            onProgress(0.65f, "Download dettagli release...")
            val obj = JSONObject(latestBody)
            if (!obj.optBoolean("draft", false)) {
                bestStable = parseReleaseObject(obj)
            }
        } else if (latestResp.first == 403 || latestResp.first == 429) {
            onProgress(0.55f, "Fallback pagina release GitHub...")
            return fetchLatestViaGitHubWebFallback(currentVersion)
        } else if (latestResp.first != 404 && latestResp.first !in 200..299) {
            throw IllegalStateException(mapHttpError(latestResp.first))
        }

        if (bestStable != null && bestStable.hasDirectApk) {
            return bestStable
        }

        // Check full recent releases list (covers pre-releases or repositories where /latest returns 404 or lacks APK)
        onProgress(0.50f, "Controllo elenco release su GitHub...")
        val listResp = executeGitHubGet(API_RELEASES_LIST, currentVersion)
        val listBody = listResp.second
        if (listResp.first == 200 && !listBody.isNullOrBlank()) {
            val bestFromList = parseReleasesArray(JSONArray(listBody))
            if (bestFromList != null) {
                onProgress(0.70f, "Lettura release trovata...")
                if (bestStable == null) return bestFromList
                val cmp = compareVersions(bestFromList.versionName, bestStable.versionName)
                return when {
                    cmp > 0 -> bestFromList
                    cmp == 0 && bestFromList.hasDirectApk -> bestFromList
                    else -> bestStable
                }
            }
        } else if (listResp.first == 403 || listResp.first == 429) {
            onProgress(0.60f, "Fallback pagina release GitHub...")
            return fetchLatestViaGitHubWebFallback(currentVersion) ?: bestStable
        } else if (listResp.first != 404 && listResp.first !in 200..299 && bestStable == null) {
            throw IllegalStateException(mapHttpError(listResp.first))
        }

        if (bestStable != null) {
            return bestStable
        }

        // Fallback to /tags?per_page=15 if repository publishes version tags without Release objects
        onProgress(0.60f, "Controllo tag versione su GitHub...")
        val tagsResp = executeGitHubGet(API_TAGS_LIST, currentVersion)
        val tagsBody = tagsResp.second
        if (tagsResp.first == 200 && !tagsBody.isNullOrBlank()) {
            return parseTagsArray(JSONArray(tagsBody))
        }
        if (tagsResp.first == 403 || tagsResp.first == 429) {
            return fetchLatestViaGitHubWebFallback(currentVersion)
        }
        if (tagsResp.first == 404) return null
        throw IllegalStateException(mapHttpError(tagsResp.first))
    }

    private fun executeGitHubGet(url: String, currentVersion: String): Pair<Int, String?> {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "WayStone39/$currentVersion (Android)")
            .build()
        return AppNetwork.baseClient.newCall(req).execute().use { resp ->
            resp.code to resp.body?.string()
        }
    }

    private fun executeWebGet(url: String, currentVersion: String): Triple<Int, String, String?> {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "text/html,application/xhtml+xml")
            .header("User-Agent", "WayStone39/$currentVersion (Android)")
            .build()
        return AppNetwork.downloadClient.newCall(req).execute().use { resp ->
            Triple(resp.code, resp.request.url.toString(), resp.body?.string())
        }
    }

    /**
     * Web fallback when GitHub REST API hits unauthenticated IP rate limit (403/429).
     */
    private fun fetchLatestViaGitHubWebFallback(currentVersion: String): GitHubReleaseInfo? {
        val (code, finalUrl, body) = executeWebGet(LATEST_RELEASE_WEB_URL, currentVersion)
        if (code in 200..299) {
            val tagFromRedirect = extractTagFromReleaseUrl(finalUrl)
            if (tagFromRedirect.isNotBlank()) {
                val expandedAssetsUrl = "$REPO_URL/releases/expanded_assets/$tagFromRedirect"
                val (_, _, assetsHtml) = runCatching {
                    executeWebGet(expandedAssetsUrl, currentVersion)
                }.getOrElse { Triple(0, "", null) }
                val combinedHtml = listOfNotNull(body, assetsHtml).joinToString("\n")
                return parseReleaseHtmlFallback(
                    tagName = tagFromRedirect,
                    releaseUrl = finalUrl,
                    html = combinedHtml
                )
            }
        }

        val (tagsCode, _, tagsBody) = executeWebGet(TAGS_WEB_URL, currentVersion)
        if (tagsCode in 200..299 && !tagsBody.isNullOrBlank()) {
            return parseTagsHtmlFallback(tagsBody)
        }
        return null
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
        val apkRegex = Regex("""href=["']([^"']*?/$REPO_OWNER/$REPO_NAME/releases/download/[^"']+\.apk)["']""", RegexOption.IGNORE_CASE)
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

        val bestApk = candidates.maxByOrNull { (_, name) -> scoreApkAssetName(name) }
        return GitHubReleaseInfo(
            tagName = tagName,
            versionName = normalizeVersionTag(tagName),
            title = "Versione $tagName",
            notes = "",
            htmlUrl = releaseUrl.ifBlank { "$REPO_URL/releases/tag/$tagName" },
            publishedAt = "",
            assetCount = candidates.size,
            apkDownloadUrl = bestApk?.first.orEmpty(),
            apkAssetName = bestApk?.second.orEmpty()
        )
    }

    fun parseTagsHtmlFallback(html: String): GitHubReleaseInfo? {
        val tagRegex = Regex("""/$REPO_OWNER/$REPO_NAME/releases/tag/([A-Za-z0-9._-]+)""")
        val tags = tagRegex.findAll(html)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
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
            publishedAt = ""
        )
    }

    fun parseReleasesArray(arr: JSONArray): GitHubReleaseInfo? {
        val candidates = mutableListOf<GitHubReleaseInfo>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false)) continue
            val info = parseReleaseObject(obj)
            if (info.versionName.isNotBlank()) {
                candidates += info
            }
        }
        return candidates.maxWithOrNull { a, b ->
            val cmp = compareVersions(a.versionName, b.versionName)
            if (cmp != 0) cmp
            else a.hasDirectApk.compareTo(b.hasDirectApk)
        }
    }

    fun parseTagsArray(arr: JSONArray): GitHubReleaseInfo? {
        val candidates = mutableListOf<GitHubReleaseInfo>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val tagName = obj.optString("name", "").trim()
            if (tagName.isNotBlank()) {
                candidates += GitHubReleaseInfo(
                    tagName = tagName,
                    versionName = normalizeVersionTag(tagName),
                    title = "Versione $tagName",
                    notes = "Tag pubblicato su GitHub.",
                    htmlUrl = "$REPO_URL/releases/tag/$tagName",
                    publishedAt = ""
                )
            }
        }
        return candidates.maxWithOrNull { a, b ->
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

        val rawVersionSource = tagName.ifBlank { title }
        return GitHubReleaseInfo(
            tagName = tagName,
            versionName = normalizeVersionTag(rawVersionSource),
            title = title.ifBlank { "Release $tagName" },
            notes = notes,
            htmlUrl = htmlUrl,
            publishedAt = publishedAt,
            assetCount = assetCount,
            primaryAssetSizeBytes = bestApk?.sizeBytes ?: primaryAssetSize,
            apkDownloadUrl = bestApk?.url.orEmpty(),
            apkAssetName = bestApk?.name.orEmpty(),
            apkSizeBytes = bestApk?.sizeBytes ?: 0L,
            apkSha256 = bestApk?.sha256.orEmpty()
        )
    }

    private fun scoreApkAssetName(name: String): Int {
        val lower = name.lowercase()
        var score = 0
        if ("release" in lower) score += 100
        if ("waystone" in lower) score += 40
        if ("universal" in lower || "arm64" in lower) score += 20
        if ("debug" in lower || "androidtest" in lower) score -= 80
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

    fun buildInstallApkIntent(context: Context, apkFile: File): Intent {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        return try {
            val intent = buildInstallApkIntent(context, apkFile)
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(UPDATE_TAG, "Unable to launch APK installer", e)
            false
        }
    }

    private fun mapHttpError(code: Int): String = when (code) {
        403, 429 -> "Limite richieste GitHub raggiunto temporaneamente ($code). Riprova più tardi."
        in 500..599 -> "Server GitHub temporaneamente non disponibile ($code)."
        else -> "Errore GitHub HTTP $code durante il controllo aggiornamenti."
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
        val aPre = normA.contains('-')
        val bPre = normB.contains('-')
        return when {
            !aPre && bPre -> 1
            aPre && !bPre -> -1
            aPre && bPre -> normA.substringAfter('-').compareTo(normB.substringAfter('-'), ignoreCase = true)
            else -> 0
        }
    }
}
