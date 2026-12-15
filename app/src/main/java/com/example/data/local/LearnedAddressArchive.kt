package com.example.data.local

import com.example.BuildConfig
import com.example.ai.RoadRoutingEngine
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

enum class ArchiveMergeStrategy(val label: String, val description: String) {
    PREFER_NEWER(
        label = "Più recente",
        description = "Per indirizzi presenti in entrambi gli archivi mantiene la correzione più recente"
    ),
    KEEP_LOCAL(
        label = "Mantieni locali",
        description = "Aggiunge solo indirizzi nuovi e conserva le tue coordinate già corrette"
    ),
    PREFER_IMPORTED(
        label = "Usa importato",
        description = "Sovrascrive le coordinate locali con quelle del file importato"
    )
}

data class ArchiveMergeResult(
    val mergedEntries: List<LearnedAddressEntity>,
    val totalRead: Int,
    val addedCount: Int,
    val updatedCount: Int,
    val combinedCount: Int,
    val skippedInvalidCount: Int
)

object AddressNormalizer {

    private val placeholderAddresses = setOf(
        "indirizzo da verificare",
        "indirizzo non rilevato",
        "indirizzo mancante",
        "fermata manuale",
        "senza indirizzo",
        "da verificare",
        "sconosciuto"
    )

    private val punctuationToSpaceRegex = Regex("[,;•()\\[\\]{}\"']+")
    private val provinceParensRegex = Regex("\\s*\\([A-Za-z]{2}\\)\\s*$")
    private val dashSeparatorRegex = Regex("\\s+[-–—]+\\s+")
    private val houseNumberPrefixRegex = Regex("(?i)\\b(?:n°|nr\\.?|num\\.?|n\\.)\\s*(?=\\d)")
    private val multiSpaceRegex = Regex("\\s+")
    private val capTokenRegex = Regex("\\b(?:it-)?\\d{5}\\b")

    fun isPlaceholderAddress(raw: String): Boolean {
        val trimmed = raw.trim().lowercase(Locale.ITALIAN)
        if (trimmed.length < 4) return true
        if (trimmed in placeholderAddresses) return true
        if (trimmed.startsWith("posizione attuale")) return true
        if (trimmed.count { it.isLetterOrDigit() } < 4) return true
        return false
    }

    fun isValidCoordinatePair(lat: Double, lng: Double): Boolean {
        if (!lat.isFinite() || !lng.isFinite()) return false
        if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return false
        if (abs(lat) < 1e-6 && abs(lng) < 1e-6) return false
        return true
    }

    fun normalizeKey(rawAddress: String): String {
        if (isPlaceholderAddress(rawAddress)) return ""
        val withoutProvince = rawAddress.replace(provinceParensRegex, "")
        val base = RoadRoutingEngine.normalizeItalianAddress(withoutProvince)
            .ifBlank { withoutProvince.trim() }
        return base
            .lowercase(Locale.ITALIAN)
            .replace(punctuationToSpaceRegex, " ")
            .replace(dashSeparatorRegex, " ")
            .replace(houseNumberPrefixRegex, "")
            .replace(multiSpaceRegex, " ")
            .trim()
    }

    fun stripCapFromKey(normalizedKey: String): String {
        if (normalizedKey.isBlank()) return ""
        return normalizedKey
            .replace(capTokenRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
    }

    fun stripCivicSuffixFromKey(normalizedKey: String): String {
        if (normalizedKey.isBlank()) return ""
        return normalizedKey
            .replace(Regex("(?i)(\\b\\d{1,4})\\s*(?:/\\s*[a-z]{1,2}|\\s+(?:bis|ter|rosso|nero))\\b"), "$1")
            .replace(multiSpaceRegex, " ")
            .trim()
    }

    fun cleanDisplayAddress(rawAddress: String): String {
        return rawAddress.replace(multiSpaceRegex, " ").trim()
    }
}

object LearnedAddressArchiveCodec {

    private const val ARCHIVE_FORMAT = "waystone39_learned_coordinates"
    private const val ARCHIVE_VERSION = 1

    data class ParsedArchive(
        val entries: List<LearnedAddressEntity>,
        val skippedInvalidCount: Int
    )

    fun exportToJson(
        entries: List<LearnedAddressEntity>,
        exportedAt: Long = System.currentTimeMillis()
    ): String {
        val sorted = entries.sortedByDescending { it.updatedAt }
        val entriesArray = JSONArray()
        sorted.forEach { e ->
            if (!AddressNormalizer.isValidCoordinatePair(e.latitude, e.longitude)) return@forEach
            val cleanKey = AddressNormalizer.normalizeKey(e.displayAddress).ifBlank { e.normalizedKey }
            if (cleanKey.isBlank()) return@forEach
            entriesArray.put(
                JSONObject().apply {
                    put("normalizedKey", cleanKey)
                    put("displayAddress", AddressNormalizer.cleanDisplayAddress(e.displayAddress))
                    put("latitude", e.latitude)
                    put("longitude", e.longitude)
                    if (e.recipientHint.isNotBlank()) put("recipientHint", e.recipientHint)
                    put("source", e.source)
                    put("correctionCount", e.correctionCount.coerceAtLeast(1))
                    put("usageCount", e.usageCount.coerceAtLeast(0))
                    put("createdAt", e.createdAt)
                    put("updatedAt", e.updatedAt)
                }
            )
        }

        return JSONObject().apply {
            put("format", ARCHIVE_FORMAT)
            put("version", ARCHIVE_VERSION)
            put("appVersion", BuildConfig.VERSION_NAME)
            put("exportedAt", exportedAt)
            put("entryCount", entriesArray.length())
            put("entries", entriesArray)
        }.toString(2)
    }

    fun parseFromJson(rawJson: String): ParsedArchive {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException("Il file selezionato è vuoto.")
        }

        val jsonArray: JSONArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val root = JSONObject(trimmed)
                when {
                    root.has("entries") -> root.getJSONArray("entries")
                    root.has("addresses") -> root.getJSONArray("addresses")
                    root.has("stops") -> root.getJSONArray("stops")
                    else -> throw IllegalArgumentException("Formato archivio non riconosciuto: campo 'entries' mancante.")
                }
            }
            else -> throw IllegalArgumentException("Il file non contiene un archivio JSON valido.")
        }

        val parsed = ArrayList<LearnedAddressEntity>(jsonArray.length())
        var skipped = 0
        val now = System.currentTimeMillis()

        for (i in 0 until jsonArray.length()) {
            val item = jsonArray.optJSONObject(i)
            if (item == null) {
                skipped++
                continue
            }
            val address = item.optString("displayAddress", "")
                .ifBlank { item.optString("address", "") }
                .ifBlank { item.optString("normalizedKey", "") }
                .trim()
            val normalizedKey = AddressNormalizer.normalizeKey(address)
            if (normalizedKey.isBlank()) {
                skipped++
                continue
            }

            val lat = when {
                item.has("latitude") -> item.optDouble("latitude", Double.NaN)
                item.has("lat") -> item.optDouble("lat", Double.NaN)
                else -> Double.NaN
            }
            val lng = when {
                item.has("longitude") -> item.optDouble("longitude", Double.NaN)
                item.has("lng") -> item.optDouble("lng", Double.NaN)
                item.has("lon") -> item.optDouble("lon", Double.NaN)
                else -> Double.NaN
            }
            if (!AddressNormalizer.isValidCoordinatePair(lat, lng)) {
                skipped++
                continue
            }

            val createdAt = item.optLong("createdAt", now).let { if (it > 0L) it else now }
            val updatedAt = item.optLong("updatedAt", createdAt).let { if (it > 0L) it else createdAt }
            val recipientHint = item.optString("recipientHint", "").trim()
            val correctionCount = item.optInt("correctionCount", 1).coerceAtLeast(1)
            val usageCount = item.optInt("usageCount", 0).coerceAtLeast(0)
            val source = item.optString("source", "IMPORTED").let {
                if (it == "MANUAL" || it == "IMPORTED") it else "IMPORTED"
            }

            parsed.add(
                LearnedAddressEntity(
                    normalizedKey = normalizedKey,
                    displayAddress = AddressNormalizer.cleanDisplayAddress(address),
                    latitude = lat,
                    longitude = lng,
                    recipientHint = recipientHint,
                    source = source,
                    correctionCount = correctionCount,
                    usageCount = usageCount,
                    createdAt = createdAt,
                    updatedAt = updatedAt
                )
            )
        }

        return ParsedArchive(entries = parsed, skippedInvalidCount = skipped)
    }

    /**
     * Integrates [incoming] entries into [existing] entries cleanly, deduplicating keys and merging
     * usage/correction statistics according to [strategy].
     */
    fun mergeEntries(
        existing: List<LearnedAddressEntity>,
        incoming: List<LearnedAddressEntity>,
        strategy: ArchiveMergeStrategy = ArchiveMergeStrategy.PREFER_NEWER,
        skippedInvalidCount: Int = 0
    ): ArchiveMergeResult {
        val byKey = LinkedHashMap<String, LearnedAddressEntity>(existing.size + incoming.size)
        existing.forEach { e ->
            val key = AddressNormalizer.normalizeKey(e.displayAddress).ifBlank { e.normalizedKey }
            if (key.isNotBlank() && AddressNormalizer.isValidCoordinatePair(e.latitude, e.longitude)) {
                byKey[key] = e.copy(normalizedKey = key)
            }
        }

        var added = 0
        var updated = 0
        var combined = 0

        incoming.forEach { rawImp ->
            val key = AddressNormalizer.normalizeKey(rawImp.displayAddress).ifBlank { rawImp.normalizedKey }
            if (key.isBlank() || !AddressNormalizer.isValidCoordinatePair(rawImp.latitude, rawImp.longitude)) {
                return@forEach
            }
            val imp = rawImp.copy(normalizedKey = key)
            val current = byKey[key]
            if (current == null) {
                byKey[key] = imp.copy(
                    source = if (imp.source == "MANUAL") "IMPORTED" else imp.source
                )
                added++
            } else {
                val distMeters = RoadRoutingEngine.haversineKm(
                    current.latitude,
                    current.longitude,
                    imp.latitude,
                    imp.longitude
                ) * 1000.0
                val sameSpot = distMeters <= 15.0

                val mergedUsage = current.usageCount + imp.usageCount
                val mergedCreated = minOf(current.createdAt, imp.createdAt)
                val mergedRecipient = current.recipientHint.ifBlank { imp.recipientHint }
                val richerDisplay = if (imp.displayAddress.length > current.displayAddress.length) {
                    imp.displayAddress
                } else {
                    current.displayAddress
                }

                if (sameSpot) {
                    byKey[key] = current.copy(
                        displayAddress = richerDisplay,
                        recipientHint = mergedRecipient,
                        correctionCount = current.correctionCount + imp.correctionCount,
                        usageCount = mergedUsage,
                        createdAt = mergedCreated,
                        updatedAt = maxOf(current.updatedAt, imp.updatedAt)
                    )
                    combined++
                } else {
                    val useIncomingCoords = when (strategy) {
                        ArchiveMergeStrategy.PREFER_NEWER -> imp.updatedAt > current.updatedAt
                        ArchiveMergeStrategy.KEEP_LOCAL -> false
                        ArchiveMergeStrategy.PREFER_IMPORTED -> true
                    }

                    if (useIncomingCoords) {
                        byKey[key] = imp.copy(
                            displayAddress = imp.displayAddress.ifBlank { current.displayAddress },
                            recipientHint = imp.recipientHint.ifBlank { mergedRecipient },
                            source = "IMPORTED",
                            correctionCount = (current.correctionCount + imp.correctionCount).coerceAtLeast(1),
                            usageCount = mergedUsage,
                            createdAt = mergedCreated,
                            updatedAt = maxOf(current.updatedAt, imp.updatedAt)
                        )
                        updated++
                    } else {
                        byKey[key] = current.copy(
                            displayAddress = current.displayAddress.ifBlank { richerDisplay },
                            recipientHint = mergedRecipient,
                            usageCount = mergedUsage,
                            createdAt = mergedCreated
                        )
                        combined++
                    }
                }
            }
        }

        return ArchiveMergeResult(
            mergedEntries = byKey.values.sortedByDescending { it.updatedAt },
            totalRead = incoming.size + skippedInvalidCount,
            addedCount = added,
            updatedCount = updated,
            combinedCount = combined,
            skippedInvalidCount = skippedInvalidCount
        )
    }
}
