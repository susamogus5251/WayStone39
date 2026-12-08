package com.example.update

import android.util.Log
import com.example.BuildConfig
import com.example.ai.AppNetwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

private const val UPDATE_TAG = "GitHubUpdateManager"

data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val publishedAt: String,
    val assetCount: Int = 0,
    val primaryAssetSizeBytes: Long = 0L
)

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

object GitHubUpdateManager {
    const val REPO_OWNER = "susamogus5251"
    const val REPO_NAME = "WayStone39"
    const val REPO_URL = "https://github.com/susamogus5251/WayStone39"
    const val RELEASES_PAGE_URL = "https://github.com/susamogus5251/WayStone39/releases"

    private const val API_LATEST_RELEASE =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val API_RELEASES_LIST =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=1"
    private const val API_TAGS_LIST =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/tags?per_page=1"

    suspend fun checkForUpdates(
        currentVersion: String = BuildConfig.VERSION_NAME,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): UpdateCheckState = withContext(Dispatchers.IO) {
        val checkedAt = System.currentTimeMillis()
        try {
            onProgress(0.15f, "Connessione a GitHub...")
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

            onProgress(0.85f, "Confronto versione (${latestResult.versionName})...")
            delay(120L)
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
        if (latestResp.first == 200 && !latestBody.isNullOrBlank()) {
            onProgress(0.65f, "Download dettagli release...")
            return parseReleaseObject(JSONObject(latestBody))
        }
        if (latestResp.first != 404 && latestResp.first !in 200..299) {
            throw IllegalStateException(mapHttpError(latestResp.first))
        }

        // Fallback to /releases?per_page=1 (covers pre-releases if /latest returns 404)
        onProgress(0.50f, "Controllo elenco release su GitHub...")
        val listResp = executeGitHubGet(API_RELEASES_LIST, currentVersion)
        val listBody = listResp.second
        if (listResp.first == 200 && !listBody.isNullOrBlank()) {
            val arr = JSONArray(listBody)
            if (arr.length() > 0) {
                onProgress(0.70f, "Lettura release trovata...")
                return parseReleaseObject(arr.getJSONObject(0))
            }
        } else if (listResp.first != 404 && listResp.first !in 200..299) {
            throw IllegalStateException(mapHttpError(listResp.first))
        }

        // Fallback to /tags?per_page=1 if repository uses tags without Release objects
        onProgress(0.60f, "Controllo tag versione su GitHub...")
        val tagsResp = executeGitHubGet(API_TAGS_LIST, currentVersion)
        val tagsBody = tagsResp.second
        if (tagsResp.first == 200 && !tagsBody.isNullOrBlank()) {
            val arr = JSONArray(tagsBody)
            if (arr.length() > 0) {
                val tagObj = arr.getJSONObject(0)
                val tagName = tagObj.optString("name", "").trim()
                if (tagName.isNotBlank()) {
                    return GitHubReleaseInfo(
                        tagName = tagName,
                        versionName = normalizeVersionTag(tagName),
                        title = "Versione $tagName",
                        notes = "Tag pubblicato su GitHub.",
                        htmlUrl = "$REPO_URL/releases/tag/$tagName",
                        publishedAt = ""
                    )
                }
            }
            return null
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

    private fun parseReleaseObject(obj: JSONObject): GitHubReleaseInfo {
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

        return GitHubReleaseInfo(
            tagName = tagName,
            versionName = normalizeVersionTag(tagName.ifBlank { title }),
            title = title.ifBlank { "Release $tagName" },
            notes = notes,
            htmlUrl = htmlUrl,
            publishedAt = publishedAt,
            assetCount = assetCount,
            primaryAssetSizeBytes = primaryAssetSize
        )
    }

    private fun mapHttpError(code: Int): String = when (code) {
        403, 429 -> "Limite richieste GitHub raggiunto temporaneamente ($code). Riprova più tardi."
        in 500..599 -> "Server GitHub temporaneamente non disponibile ($code)."
        else -> "Errore GitHub HTTP $code durante il controllo aggiornamenti."
    }

    fun normalizeVersionTag(raw: String): String {
        return raw.trim()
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
