package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.location.Geocoder
import android.os.Build
import android.util.Base64
import android.util.Log
import android.util.LruCache
import androidx.core.graphics.scale
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.IcyRoadEntity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "WayStoneAiService"
private const val PRIMARY_MODEL = "gemini-2.5-flash"
private const val FALLBACK_MODEL = "gemini-2.5-flash-lite"

class MissingPersonalAiKeyException :
    IllegalStateException("Configura la tua chiave Google AI Studio nel menu per usare l'AI con il tuo account Google.")

data class AmbiguousChar(
    val index: Int,
    val detected: Char,
    val alternatives: String
)

data class LabelScanResult(
    val code39: String,
    val ambiguousChars: List<AmbiguousChar>,
    val parcelType: String, // "PACCO" or "RACCOMANDATA"
    val address: String,
    val recipientName: String,
    val phoneNumber: String,
    val details: String,
    val rawText: String = "",
    val usedOnlineAi: Boolean = false
) {
    fun encodeAmbiguous(): String =
        ambiguousChars.joinToString("|") { "${it.index}:${it.alternatives}" }

    companion object {
        fun decodeAmbiguous(encoded: String): List<AmbiguousChar> {
            if (encoded.isBlank()) return emptyList()
            return encoded.split("|").mapNotNull { part ->
                val pieces = part.split(":")
                if (pieces.size == 2) {
                    val idx = pieces[0].toIntOrNull() ?: return@mapNotNull null
                    val alts = pieces[1]
                    AmbiguousChar(idx, alts.firstOrNull() ?: '?', alts)
                } else null
            }
        }
    }
}

data class MapsSourceLink(
    val title: String,
    val uri: String,
    val placeId: String = ""
)

data class OptimizedStopOutput(
    val stopId: Long,
    val orderIndex: Int,
    val latitude: Double?,
    val longitude: Double?,
    val isAddressFound: Boolean,
    val iceWarning: String = "",
    val normalizedAddress: String? = null
)

data class RouteOptimizationResult(
    val orderedStops: List<OptimizedStopOutput>,
    val startLat: Double?,
    val startLng: Double?,
    val endLat: Double?,
    val endLng: Double?,
    val estimatedDriveMinutes: Int,
    val summary: String,
    val mapsSources: List<MapsSourceLink>,
    val usedOnlineAi: Boolean,
    val routePolyline: List<Pair<Double, Double>> = emptyList()
)

class WayStoneAiService {

    private val offlineRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val geocodeCache = LruCache<String, Pair<Double, Double>>(350)
    @Volatile
    private var geocodeDiskLoaded = false
    private val geocodeDiskLock = Any()

    private fun geocodeCacheKey(address: String): String {
        val norm = RoadRoutingEngine.normalizeItalianAddress(address)
        return (if (norm.length >= 4) norm else address.trim())
            .lowercase(Locale.ITALIAN)
            .replace(Regex("\\s+"), " ")
    }

    private fun loadGeocodeDiskCacheIfNeeded(context: Context) {
        if (geocodeDiskLoaded) return
        synchronized(geocodeDiskLock) {
            if (geocodeDiskLoaded) return
            geocodeDiskLoaded = true
            try {
                val file = File(context.cacheDir, "geocode_cache.json")
                if (!file.exists()) return
                val obj = JSONObject(file.readText())
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = obj.optJSONArray(k) ?: continue
                    if (arr.length() >= 2) {
                        val lat = arr.optDouble(0)
                        val lng = arr.optDouble(1)
                        if (!lat.isNaN() && !lng.isNaN()) {
                            geocodeCache.put(k, lat to lng)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun saveGeocodeToDisk(context: Context?, key: String, coords: Pair<Double, Double>) {
        if (context == null) return
        synchronized(geocodeDiskLock) {
            try {
                val file = File(context.cacheDir, "geocode_cache.json")
                val obj = if (file.exists()) {
                    try {
                        JSONObject(file.readText())
                    } catch (_: Exception) {
                        JSONObject()
                    }
                } else JSONObject()
                obj.put(key, JSONArray().put(coords.first).put(coords.second))
                // Cap disk cache at ~350 entries to stay compact
                if (obj.length() > 350) {
                    val toRemove = obj.keys().asSequence().take(obj.length() - 300).toList()
                    toRemove.forEach { obj.remove(it) }
                }
                file.writeText(obj.toString())
            } catch (_: Exception) {
            }
        }
    }

    fun rememberManualCoordinates(context: Context?, address: String, lat: Double, lng: Double) {
        if (!lat.isFinite() || !lng.isFinite()) return
        val key = geocodeCacheKey(address)
        if (key.length < 4) return
        val pair = lat to lng
        geocodeCache.put(key, pair)
        saveGeocodeToDisk(context, key, pair)
    }

    private val labelResponseSchemaJson: JSONObject by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put("properties", JSONObject().apply {
                put("code39", JSONObject().apply {
                    put("type", "STRING")
                    put("description", "13-char CODE39 tracking code (0-9 A-Z - . $ / + %)")
                })
                put("ambiguous", JSONObject().apply {
                    put("type", "ARRAY")
                    put("items", JSONObject().apply {
                        put("type", "OBJECT")
                        put("properties", JSONObject().apply {
                            put("index", JSONObject().apply { put("type", "INTEGER") })
                            put("alternatives", JSONObject().apply { put("type", "STRING") })
                        })
                    })
                })
                put("parcelType", JSONObject().apply {
                    put("type", "STRING")
                    put("enum", JSONArray().put("PACCO").put("RACCOMANDATA"))
                })
                put("address", JSONObject().apply {
                    put("type", "STRING")
                    put("description", "ONLY recipient (DESTINATARIO/A/TO/CONSEGNA) Italian delivery street, number, CAP, city. Strictly IGNORE sender (MITTENTE/MITT/DA/FROM/SPEDITORE/RESO) address.")
                })
                put("recipientName", JSONObject().apply {
                    put("type", "STRING")
                    put("description", "ONLY recipient name. Strictly IGNORE sender name/company in MITTENTE/FROM/DA.")
                })
                put("phoneNumber", JSONObject().apply {
                    put("type", "STRING")
                    put("description", "ONLY recipient phone number; empty if absent or if only sender phone is visible.")
                })
                put("details", JSONObject().apply {
                    put("type", "STRING")
                    put("description", "ONLY recipient delivery notes (citofono, piano, scala, int, cancello, contrassegno). Empty if none; IGNORE sender data, weight, dates, bay/hub codes.")
                })
            })
            put("required", JSONArray().put("code39").put("parcelType").put("address"))
        }
    }

    private val geocodeResponseSchemaJson: JSONObject by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put("properties", JSONObject().apply {
                put("found", JSONObject().apply { put("type", "BOOLEAN") })
                put("lat", JSONObject().apply { put("type", "NUMBER") })
                put("lng", JSONObject().apply { put("type", "NUMBER") })
            })
            put("required", JSONArray().put("found"))
        }
    }

    private suspend fun callPersonalGeminiJson(
        apiKey: String,
        promptText: String,
        bitmap: Bitmap? = null,
        responseSchema: JSONObject? = null,
        maxOutputTokens: Int = 512,
        primaryThinkingBudget: Int = 256
    ): String {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) throw MissingPersonalAiKeyException()

        val imageBase64: String? = if (bitmap != null) {
            withContext(Dispatchers.Default) {
                val scaled = scaleBitmapIfNeeded(bitmap, maxDim = 768)
                try {
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                } finally {
                    if (scaled !== bitmap && !scaled.isRecycled) {
                        scaled.recycle()
                    }
                }
            }
        } else null

        suspend fun invokeModel(modelName: String, thinkingBudget: Int): String = withContext(Dispatchers.IO) {
            val parts = JSONArray().apply {
                if (imageBase64 != null) {
                    put(JSONObject().apply {
                        put("inline_data", JSONObject().apply {
                            put("mime_type", "image/jpeg")
                            put("data", imageBase64)
                        })
                    })
                }
                put(JSONObject().apply { put("text", promptText) })
            }

            val genConfig = JSONObject().apply {
                put("responseMimeType", "application/json")
                put("maxOutputTokens", maxOutputTokens)
                put("temperature", 0.1)
                if (responseSchema != null) {
                    put("responseSchema", responseSchema)
                }
                put("thinkingConfig", JSONObject().apply {
                    put("thinkingBudget", thinkingBudget)
                })
            }

            val payload = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", parts)
                }))
                put("generationConfig", genConfig)
            }

            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent")
                .header("x-goog-api-key", cleanKey)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            AppNetwork.aiClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val code = resp.code
                    val errMsg = try {
                        JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
                    } catch (_: Exception) {
                        ""
                    }
                    when (code) {
                        400, 401, 403 -> throw NonTransientAiKeyException(
                            if (code == 400 && errMsg.contains("API key", ignoreCase = true) || code == 401 || code == 403) {
                                "Chiave Google AI Studio non valida o senza permessi ($code). Verifica nel menu."
                            } else {
                                "Richiesta AI rifiutata ($code): ${errMsg.ifBlank { "verifica chiave" }}"
                            }
                        )
                        429, 500, 502, 503, 504 -> throw TransientAiHttpException(
                            code,
                            errMsg.ifBlank { "Servizio AI temporaneamente occupato ($code)." }
                        )
                        else -> throw IllegalStateException("Errore Gemini HTTP $code: ${errMsg.ifBlank { "risposta non valida" }}")
                    }
                }

                val root = JSONObject(body)
                val candidates = root.optJSONArray("candidates") ?: JSONArray()
                val first = candidates.optJSONObject(0)
                val contentObj = first?.optJSONObject("content")
                val respParts = contentObj?.optJSONArray("parts") ?: JSONArray()
                val sb = StringBuilder()
                for (i in 0 until respParts.length()) {
                    val part = respParts.optJSONObject(i) ?: continue
                    if (!part.optBoolean("thought", false)) {
                        sb.append(part.optString("text", ""))
                    }
                }
                sb.toString().trim()
            }
        }

        return try {
            withTimeout(22_000L) { invokeModel(PRIMARY_MODEL, primaryThinkingBudget) }
        } catch (e: NonTransientAiKeyException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Primary personal Gemini call failed, trying $FALLBACK_MODEL", e)
            withTimeout(26_000L) { invokeModel(FALLBACK_MODEL, 0) }
        }
    }

    private class NonTransientAiKeyException(message: String) : IllegalStateException(message)
    private class TransientAiHttpException(val statusCode: Int, message: String) : IllegalStateException(message)

    suspend fun analyzeLabelImage(
        bitmap: Bitmap,
        isOnline: Boolean,
        personalApiKey: String = ""
    ): LabelScanResult {
        if (!isOnline) {
            return analyzeLabelOffline(bitmap)
        }
        if (personalApiKey.isBlank()) {
            throw MissingPersonalAiKeyException()
        }

        // Token-minimal telegraphic Italian prompt + 768px 1-tile JPEG, strictly ignoring sender (mittente)
        val compactPrompt =
            "Estrai etichetta corriere IT JSON. IGNORA COMPLETAMENTE mittente (MITTENTE/MITT/DA/FROM/SPEDITORE/RESO): estrai SOLO dati DESTINATARIO (DEST/A/TO/CONSEGNA). " +
                "code39 (13 car 0-9 A-Z - . $ / + %, segnala ambigui 0/O 1/I 5/S 8/B); " +
                "parcelType (RACCOMANDATA se Racc/A.R./Atti/AG else PACCO); " +
                "address (SOLO via, civico, CAP, citta destinatario); recipientName (SOLO destinatario); phoneNumber (SOLO tel destinatario, vuoto se assente); " +
                "details (SOLO citofono/piano/scala/int/cancello/contrassegno/note consegna destinatario; NO dati mittente, peso, date, codici baia/linea/hub)."

        val jsonText = callPersonalGeminiJson(
            apiKey = personalApiKey,
            promptText = compactPrompt,
            bitmap = bitmap,
            responseSchema = labelResponseSchemaJson,
            maxOutputTokens = 512,
            primaryThinkingBudget = 256
        )
        if (jsonText.isBlank()) {
            throw IllegalStateException("Risposta AI vuota durante l'analisi dell'etichetta.")
        }
        val obj = extractJsonObject(jsonText)
            ?: throw IllegalStateException("Formato risposta AI non valido.")
        val rawCode = obj.optString("code39", "").uppercase(Locale.ROOT).trim()
        val ambiguousArr = obj.optJSONArray("ambiguous") ?: JSONArray()
        val ambiguousList = (0 until ambiguousArr.length()).mapNotNull { i ->
            val item = ambiguousArr.optJSONObject(i) ?: return@mapNotNull null
            val idx = item.optInt("index", -1)
            val alts = item.optString("alternatives", "")
            if (idx in rawCode.indices && alts.isNotBlank()) {
                AmbiguousChar(idx, rawCode[idx], alts)
            } else null
        }

        return LabelScanResult(
            code39 = rawCode,
            ambiguousChars = ambiguousList,
            parcelType = obj.optString("parcelType", "PACCO").let {
                if (it == "RACCOMANDATA") "RACCOMANDATA" else "PACCO"
            },
            address = obj.optString("address", "").trim(),
            recipientName = obj.optString("recipientName", "").trim(),
            phoneNumber = obj.optString("phoneNumber", "").trim(),
            details = sanitizeDeliveryDetails(obj.optString("details", "")),
            usedOnlineAi = true
        )
    }

    suspend fun analyzeLabelOffline(bitmap: Bitmap): LabelScanResult {
        val image = InputImage.fromBitmap(bitmap, 0)
        val rawText = suspendCancellableCoroutine { cont ->
            offlineRecognizer.process(image)
                .addOnSuccessListener { result ->
                    val blockText = result.textBlocks
                        .mapNotNull { block -> block.text.trim().takeIf { it.isNotBlank() } }
                        .joinToString("\n\n")
                    cont.resume(blockText.ifBlank { result.text })
                }
                .addOnFailureListener { exc -> cont.resumeWithException(exc) }
        }
        return parseTextOffline(rawText)
    }

    private enum class LabelSectionRole { UNKNOWN, SENDER, RECIPIENT }

    private data class LabelSection(
        val role: LabelSectionRole,
        val lines: MutableList<String> = mutableListOf(),
        var hasStreet: Boolean = false,
        var hasCap: Boolean = false
    )

    fun parseTextOffline(rawText: String): LabelScanResult {
        val upperAll = rawText.uppercase(Locale.ITALIAN)

        val isRaccomandata = listOf(
            "RACCOMANDATA", "RACC.", "A.R.", "A/R", "ATTI GIUDIZIARI",
            "AVVISO DI RICEVIMENTO", "POSTA1", "POSTA4", "AG "
        ).any { it in upperAll }
        val parcelType = if (isRaccomandata) "RACCOMANDATA" else "PACCO"

        val tokenRegex = Regex("[A-Z0-9\\-\\.\\$/\\+%]{10,16}")
        val candidates = upperAll.replace(" ", "").let { compact ->
            tokenRegex.findAll(upperAll).map { it.value }.toList() +
                listOfNotNull(Regex("[A-Z0-9]{13}").find(compact)?.value)
        }
        val best13 = candidates
            .sortedByDescending { token ->
                val lenScore = if (token.length == 13) 10 else 0
                val digitScore = token.count { it.isDigit() }
                lenScore + digitScore
            }
            .firstOrNull()
            ?.take(13)
            ?.padEnd(13, '0')
            ?: ""

        val ambiguousList = mutableListOf<AmbiguousChar>()
        best13.forEachIndexed { idx, ch ->
            when (ch) {
                '0' -> ambiguousList.add(AmbiguousChar(idx, ch, "0/O/D"))
                'O' -> ambiguousList.add(AmbiguousChar(idx, ch, "O/0/Q"))
                '1' -> ambiguousList.add(AmbiguousChar(idx, ch, "1/I/L"))
                'I' -> ambiguousList.add(AmbiguousChar(idx, ch, "I/1/L"))
                '5' -> ambiguousList.add(AmbiguousChar(idx, ch, "5/S"))
                'S' -> ambiguousList.add(AmbiguousChar(idx, ch, "S/5"))
                '8' -> ambiguousList.add(AmbiguousChar(idx, ch, "8/B"))
                'B' -> ambiguousList.add(AmbiguousChar(idx, ch, "B/8"))
                '2' -> ambiguousList.add(AmbiguousChar(idx, ch, "2/Z"))
            }
        }

        val phoneRegex = Regex("(?:\\+39|0039)?\\s*(?:3\\d{2}|0\\d{1,3})[\\s\\-\\.]?\\d{3,4}[\\s\\-\\.]?\\d{3,4}")
        val mobilePhoneRegex = Regex("(?:\\+39|0039)?\\s*3\\d{2}[\\s\\-\\.]?\\d{3,4}[\\s\\-\\.]?\\d{3,4}")
        val streetRegex = Regex(
            "(?i)(?:\\b(?:via|viale|piazza|piazzetta|piazzale|corso|strada|vicolo|vico|largo|lungomare|lungotevere|lungarno|circonvallazione|salita|discesa|traversa|localita|località|frazione|borgata|borgo|contrada|rione)|\\b(?:v\\.le|p\\.zza|p\\.za|c\\.so|l\\.go|loc\\.|fraz\\.|c\\.da|s\\.s\\.|s\\.p\\.)(?=\\s)).*"
        )
        val capRegex = Regex("(?:IT-)?\\b\\d{5}(?:\\s*-\\s*|\\s+)[A-Za-zÀ-ÿ'\\s()]{2,}")
        val detailKeywords = listOf(
            "CITOFONO", "CAMPANELLO", "PIANO", "SCALA", "INTERNO", "INT.",
            "CANCELLO", "PORTINERIA", "CUSTODE", "CONTRASSEGNO", "INDICAZIONI",
            "NOTE", "LASCIARE", "CONSEGNARE", "CHIAMARE", "SUONARE",
            "PALAZZINA", "CORTILE", "PRESSO", "C/O", "ORARIO"
        )
        val nonNameStartRegex = Regex(
            "^\\s*(?:TEL|CELL|FAX|MAIL|E-?MAIL|P\\.?\\s*IVA|C\\.?\\s*F|COD\\.?\\s*FISC|ORDINE|RIF|TRACKING|SPEDIZIONE|PESO|WEIGHT|DATA|CORRIERE|CITOFONO|CAMPANELLO|PIANO|SCALA|INTERNO|INT|CANCELLO|CONTRASSEGNO|NOTE|INDICAZIONI|ORARIO|CONSEGNARE|LASCIARE|SUONARE|CHIAMARE|POSTE\\s+ITALIANE|SDA\\s+EXPRESS|BRT\\s+CORRIERE|GLS\\s+ITALY|DHL\\s+EXPRESS|INPOST|CRONO)\\b",
            RegexOption.IGNORE_CASE
        )

        val inlineHeaderSplitRegex = Regex(
            "(?:\\s*\\|\\s*|\\s+)(?=(?:DATI\\s+MITTENTE|RIF\\.?\\s*MITTENTE|MITTENTE|MITT\\.?|SPEDITORE|SPEDITO\\s+DA|RETURN\\s+TO|RESO\\s+A|DESTINATARIO|DEST\\.?|CONSEGNARE\\s+A|CONSEGNA\\s+A|SHIP\\s+TO|DELIVER\\s+TO|RECIPIENT)\\s*[:\\-])",
            RegexOption.IGNORE_CASE
        )
        val senderHeaderRegex = Regex(
            "^\\s*(?:(?:DATI\\s+MITTENTE|RIF\\.?\\s*MITTENTE|MITTENTE|MITT\\.?|SPEDITORE|SPEDITO\\s+DA|INVIATO\\s+DA|ORDINE\\s+DA|RETURN\\s+TO|RESO\\s+A|SENDER|SHIPPER)(?:\\s*[:\\-]|\\s+|$)|(?:FROM|DA|RESO)(?:\\s*[:\\-]|\\s*$))",
            RegexOption.IGNORE_CASE
        )
        val recipientHeaderRegex = Regex(
            "^\\s*(?:(?:INDIRIZZO\\s+DI\\s+CONSEGNA|PRESSO\\s+DESTINATARIO|DESTINATARIO|DESTINAZIONE|DEST\\.?|CONSEGNARE\\s+A|CONSEGNA\\s+A|SPEDIRE\\s+A|SHIP\\s+TO|DELIVER\\s+TO|RECIPIENT)(?:\\s*[:\\-]|\\s+|$)|(?:CONSEGNA|DEST|A|TO)(?:\\s*[:\\-]|\\s*$))",
            RegexOption.IGNORE_CASE
        )
        val senderCorporateHintRegex = Regex(
            "(?i)\\b(s\\.r\\.l\\.?|srl|s\\.p\\.a\\.?|spa|s\\.a\\.s\\.?|snc|logistic|logistica|magazzino|warehouse|fulfillment|amazon|zalando|vinted|ebay|p\\.\\s*iva|servizio\\s+clienti|res[oi]|return)\\b"
        )

        val preprocessedLines = rawText
            .replace(inlineHeaderSplitRegex, "\n")
            .lines()
            .map { it.trim() }

        val sections = mutableListOf<LabelSection>()
        var currentSection = LabelSection(LabelSectionRole.UNKNOWN)
        var previousWasBlank = false

        fun commitCurrentAndStart(role: LabelSectionRole) {
            if (currentSection.lines.isNotEmpty() || currentSection.role != LabelSectionRole.UNKNOWN) {
                sections.add(currentSection)
            }
            currentSection = LabelSection(role)
        }

        fun appendToCurrent(line: String) {
            currentSection.lines.add(line)
            if (streetRegex.containsMatchIn(line)) currentSection.hasStreet = true
            if (capRegex.containsMatchIn(line)) currentSection.hasCap = true
        }

        fun lookaheadHasAddressBeforeNextHeader(fromIndex: Int): Pair<Boolean, Boolean> {
            // Returns (hasStreetFirst, hasAnyAddress)
            for (j in fromIndex until preprocessedLines.size) {
                val next = preprocessedLines[j]
                if (next.isEmpty()) continue
                if (senderHeaderRegex.containsMatchIn(next) || recipientHeaderRegex.containsMatchIn(next)) {
                    break
                }
                if (streetRegex.containsMatchIn(next)) return true to true
                if (capRegex.containsMatchIn(next)) return false to true
            }
            return false to false
        }

        for (i in preprocessedLines.indices) {
            val line = preprocessedLines[i]
            if (line.isEmpty()) {
                previousWasBlank = true
                continue
            }

            val senderMatch = senderHeaderRegex.find(line)
            if (senderMatch != null) {
                commitCurrentAndStart(LabelSectionRole.SENDER)
                val remainder = line.removeRange(senderMatch.range).trim().trimStart(':', '-', ' ').trim()
                if (remainder.isNotBlank()) appendToCurrent(remainder)
                previousWasBlank = false
                continue
            }

            val recipientMatch = recipientHeaderRegex.find(line)
            if (recipientMatch != null) {
                commitCurrentAndStart(LabelSectionRole.RECIPIENT)
                val remainder = line.removeRange(recipientMatch.range).trim().trimStart(':', '-', ' ').trim()
                if (remainder.isNotBlank()) appendToCurrent(remainder)
                previousWasBlank = false
                continue
            }

            val isStreet = streetRegex.containsMatchIn(line)
            val isCap = capRegex.containsMatchIn(line)
            val isPhone = phoneRegex.containsMatchIn(line) && line.count { it.isDigit() } >= 6
            val isDetail = detailKeywords.any { line.contains(it, ignoreCase = true) }
            val isNoise = line == best13 || isLogisticsPackageNoise(line) || line.count { it.isLetter() } < 3

            val shouldStartNewBlock = when {
                currentSection.hasCap && (isStreet || isCap) -> true
                currentSection.hasCap && !isPhone && !isDetail && !isNoise -> {
                    val (_, hasAnyAddrAhead) = lookaheadHasAddressBeforeNextHeader(i + 1)
                    previousWasBlank || hasAnyAddrAhead
                }
                currentSection.hasStreet && !currentSection.hasCap && isStreet -> true
                currentSection.hasStreet && !currentSection.hasCap && previousWasBlank &&
                    !isCap && !isPhone && !isDetail && !isNoise -> {
                    val (hasStreetBeforeCap, _) = lookaheadHasAddressBeforeNextHeader(i + 1)
                    hasStreetBeforeCap
                }
                else -> false
            }

            if (shouldStartNewBlock) {
                commitCurrentAndStart(LabelSectionRole.UNKNOWN)
            }
            appendToCurrent(line)
            previousWasBlank = false
        }
        if (currentSection.lines.isNotEmpty()) {
            sections.add(currentSection)
        }

        val nonSenderSections = sections.filter { it.role != LabelSectionRole.SENDER && it.lines.isNotEmpty() }
        val chosenSection: LabelSection? = if (nonSenderSections.isEmpty()) {
            null
        } else {
            val explicitRecipients = nonSenderSections.filter { it.role == LabelSectionRole.RECIPIENT }
            if (explicitRecipients.isNotEmpty()) {
                explicitRecipients.maxByOrNull { s ->
                    (if (s.hasStreet) 4 else 0) + (if (s.hasCap) 4 else 0) + s.lines.size
                }
            } else {
                val addressCandidates = nonSenderSections.filter { it.hasStreet || it.hasCap }
                when {
                    addressCandidates.isEmpty() -> nonSenderSections.lastOrNull()
                    addressCandidates.size == 1 -> addressCandidates.first()
                    else -> addressCandidates.withIndex().maxByOrNull { (idx, s) ->
                        var score = 0
                        if (s.hasStreet && s.hasCap) score += 20 else score += 10
                        if (s.lines.any { l -> detailKeywords.any { l.contains(it, ignoreCase = true) } }) score += 8
                        if (s.lines.any { mobilePhoneRegex.containsMatchIn(it) }) score += 4
                        if (s.lines.any { senderCorporateHintRegex.containsMatchIn(it) }) score -= 12
                        score += idx * 6 // Prefer lower/later block when top block is unlabelled sender
                        score
                    }?.value
                }
            }
        }

        val targetLines = chosenSection?.lines.orEmpty()
        val targetText = targetLines.joinToString("\n")

        val detectedPhone = phoneRegex.find(targetText)?.value?.replace(Regex("\\s+"), " ")?.trim() ?: ""

        val addressLines = mutableListOf<String>()
        var inlineNameCandidate = ""
        targetLines.forEachIndexed { i, line ->
            val streetMatch = streetRegex.find(line)
            if (streetMatch != null) {
                val prefix = line.substring(0, streetMatch.range.first).trim()
                val cleanPrefix = prefix.trimEnd('-', ':', ',', ' ').trim()
                if (cleanPrefix.isNotBlank() &&
                    inlineNameCandidate.isBlank() &&
                    !nonNameStartRegex.containsMatchIn(cleanPrefix) &&
                    cleanPrefix.count { it.isLetter() } >= 4 &&
                    cleanPrefix.count { it.isDigit() } <= 2
                ) {
                    inlineNameCandidate = cleanPrefix
                }
                val cleanStreetPart = line.substring(streetMatch.range.first)
                    .replace(Regex("(?i)\\s*[-•,]?\\s*(?:TEL\\.?|CELL\\.?)\\s*[:\\-]?\\s*" + phoneRegex.pattern + ".*$"), "")
                    .trim()
                    .trimEnd('-', ',', ' ')
                if (cleanStreetPart.isNotBlank()) addressLines.add(cleanStreetPart)

                val next = targetLines.getOrNull(i + 1)
                if (next != null && capRegex.containsMatchIn(next)) {
                    val cleanNext = next
                        .replace(Regex("(?i)\\s*[-•,]?\\s*(?:TEL\\.?|CELL\\.?)\\s*[:\\-]?\\s*" + phoneRegex.pattern + ".*$"), "")
                        .trim()
                        .trimEnd('-', ',', ' ')
                    if (cleanNext.isNotBlank()) addressLines.add(cleanNext)
                }
            } else if (addressLines.isEmpty() && capRegex.containsMatchIn(line)) {
                val cleanCap = line
                    .replace(Regex("(?i)\\s*[-•,]?\\s*(?:TEL\\.?|CELL\\.?)\\s*[:\\-]?\\s*" + phoneRegex.pattern + ".*$"), "")
                    .trim()
                    .trimEnd('-', ',', ' ')
                if (cleanCap.isNotBlank()) addressLines.add(cleanCap)
            }
        }
        val detectedAddress = addressLines.distinct().joinToString(", ").trim()

        val recipient = targetLines.firstOrNull { line ->
            !streetRegex.containsMatchIn(line) &&
                !capRegex.containsMatchIn(line) &&
                !phoneRegex.containsMatchIn(line) &&
                !nonNameStartRegex.containsMatchIn(line) &&
                !isLogisticsPackageNoise(line) &&
                line != best13 &&
                !line.contains("RACCOMANDATA", ignoreCase = true) &&
                line.count { it.isLetter() } >= 4 &&
                line.count { it.isDigit() } <= 2
        }?.trim()?.takeIf { it.isNotBlank() } ?: inlineNameCandidate

        val rawDetails = targetLines.filter { l ->
            detailKeywords.any { k -> l.contains(k, ignoreCase = true) } &&
                !(streetRegex.containsMatchIn(l) && !listOf("CITOFONO", "CAMPANELLO", "PIANO", "SCALA", "INTERNO", "INT.", "CANCELLO", "PORTINERIA", "CONTRASSEGNO").any { l.contains(it, ignoreCase = true) })
        }.joinToString(" • ")
        val details = sanitizeDeliveryDetails(rawDetails)

        return LabelScanResult(
            code39 = best13,
            ambiguousChars = ambiguousList.take(5),
            parcelType = parcelType,
            address = detectedAddress,
            recipientName = recipient,
            phoneNumber = detectedPhone,
            details = details,
            rawText = rawText,
            usedOnlineAi = false
        )
    }

    private fun sanitizeDeliveryDetails(raw: String): String {
        if (raw.isBlank()) return ""
        val primaryChunks = raw.split('•', '\n', ';')
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val cleaned = primaryChunks.mapNotNull { chunk ->
            val subParts = chunk.split(',')
                .map { it.trim() }
                .filter { part -> part.isNotBlank() && !isLogisticsPackageNoise(part) }
            val joined = subParts.joinToString(", ").trim()
            joined.takeIf { it.isNotBlank() && !isLogisticsPackageNoise(it) }
        }
        return cleaned.distinct().joinToString(" • ").trim()
    }

    private fun isLogisticsPackageNoise(token: String): Boolean {
        val t = token.trim()
        if (t.isEmpty()) return true
        val upper = t.uppercase(Locale.ROOT)

        if (Regex("^\\d+(?:[.,]\\d+)?\\s*(?:G|GR|GRAMMI|KG|LB|OZ|CM|MM|M)$").matches(upper)) return true
        if (Regex("^\\d+(?:[.,]\\d+)?\\s*[X×]\\s*\\d+(?:[.,]\\d+)?(?:\\s*[X×]\\s*\\d+(?:[.,]\\d+)?)?(?:\\s*(?:CM|MM))?$").matches(upper)) return true
        if (Regex("^(?:PESO|WEIGHT|WT)[:\\s]*\\d+(?:[.,]\\d+)?\\s*(?:G|GR|KG|LB)?$").matches(upper)) return true

        if (Regex("^(?:LUN|MAR|MER|GIO|VEN|SAB|DOM|MON|TUE|WED|THU|FRI|SAT|SUN)\\s+\\d{1,2}[-/][A-Z0-9]{2,4}(?:[-/]\\d{2,4})?$").matches(upper)) return true
        if (Regex("^\\d{1,2}[-/](?:GEN|FEB|MAR|APR|MAG|GIU|LUG|AGO|SET|OTT|NOV|DIC|JAN|MAY|JUN|JUL|AUG|SEP|OCT|DEC)(?:[-/]\\d{2,4})?$").matches(upper)) return true

        if (upper.contains('_') && !upper.contains(' ')) return true
        if (Regex("^[A-Z0-9]{1,6}(?:[-_][A-Z0-9]{1,8}){2,}$").matches(upper)) return true
        if (Regex("^\\d{1,3}[A-Z]{1,3}$").matches(upper)) return true
        if (Regex("^(?:LIN|LINEA|BAY|BAIA|HUB|PRG|SORT|DEP|ZONA|ZONE|TRK|BOX|PLT|COLLO|COLLI)[-_: ]*\\d{1,4}[A-Z]?$").matches(upper)) return true
        if (Regex("^[A-Z]{2,5}\\d{1,4}[A-Z]?$").matches(upper) && !upper.startsWith("INT")) return true

        return false
    }

    /**
     * Real fastest + shortest road route optimization using zero AI tokens:
     * - Online: Geocoder/Nominatim -> OSRM matrix -> Held-Karp (<=12) or 2-opt/Or-opt (>12) -> OSRM real road polyline with icy-road avoidance.
     * - Offline: Blended Haversine/Manhattan cost matrix + icy-road conflict penalty -> Held-Karp / 2-opt/Or-opt -> detour-aware / cached road polyline.
     */
    suspend fun optimizeRoute(
        context: Context,
        startAddress: String,
        startLat: Double?,
        startLng: Double?,
        endAddress: String,
        endLat: Double?,
        endLng: Double?,
        stops: List<DeliveryStopEntity>,
        icyRoads: List<IcyRoadEntity>,
        isOnline: Boolean,
        userLat: Double?,
        userLng: Double?,
        personalApiKey: String = ""
    ): RouteOptimizationResult {
        if (stops.isEmpty()) {
            return RouteOptimizationResult(
                orderedStops = emptyList(),
                startLat = startLat,
                startLng = startLng,
                endLat = endLat,
                endLng = endLng,
                estimatedDriveMinutes = 0,
                summary = "Nessuna fermata da ottimizzare.",
                mapsSources = emptyList(),
                usedOnlineAi = false,
                routePolyline = emptyList()
            )
        }

        if (!isOnline) {
            return optimizeRouteOffline(
                startLat = startLat ?: userLat,
                startLng = startLng ?: userLng,
                endLat = endLat,
                endLng = endLng,
                stops = stops,
                icyRoads = icyRoads,
                context = context
            )
        }

        val nearLat = startLat ?: userLat ?: stops.firstNotNullOfOrNull { it.latitude }
        val nearLng = startLng ?: userLng ?: stops.firstNotNullOfOrNull { it.longitude }

        // 1. Resolve Start & End coords in parallel (0 AI tokens first)
        var resolvedStartLat = startLat
        var resolvedStartLng = startLng
        var resolvedEndLat = endLat
        var resolvedEndLng = endLng

        coroutineScope {
            val startDeferred = if ((resolvedStartLat == null || resolvedStartLng == null) && startAddress.isNotBlank()) {
                async { geocodeRoughCoordinates(context, startAddress, true, nearLat, nearLng, personalApiKey) }
            } else null
            val endDeferred = if ((resolvedEndLat == null || resolvedEndLng == null) && endAddress.isNotBlank()) {
                async { geocodeRoughCoordinates(context, endAddress, true, nearLat, nearLng, personalApiKey) }
            } else null

            startDeferred?.await()?.let { geo ->
                resolvedStartLat = geo.first
                resolvedStartLng = geo.second
            }
            endDeferred?.await()?.let { geo ->
                resolvedEndLat = geo.first
                resolvedEndLng = geo.second
            }
        }
        if (resolvedStartLat == null || resolvedStartLng == null) {
            resolvedStartLat = userLat
            resolvedStartLng = userLng
        }

        val biasLat = resolvedStartLat ?: nearLat
        val biasLng = resolvedStartLng ?: nearLng

        // 2. Resolve missing stop coordinates & active icy-road endpoints concurrently (bounded Semaphore(4))
        val geocodeSemaphore = Semaphore(4)
        val resolvedStops: List<DeliveryStopEntity>
        val resolvedIcyRoads: List<IcyRoadEntity>
        coroutineScope {
            val stopJobs = stops.map { s ->
                async {
                    if (s.latitude != null && s.longitude != null) {
                        if (!s.isAddressFound) s.copy(isAddressFound = true) else s
                    } else {
                        val geo = geocodeSemaphore.withPermit {
                            geocodeRoughCoordinates(
                                context = context,
                                address = s.address,
                                isOnline = true,
                                nearLat = biasLat,
                                nearLng = biasLng,
                                personalApiKey = personalApiKey
                            )
                        }
                        if (geo != null) {
                            s.copy(latitude = geo.first, longitude = geo.second, isAddressFound = true)
                        } else {
                            s.copy(isAddressFound = false)
                        }
                    }
                }
            }

            val icyJobs = icyRoads.map { road ->
                async {
                    if (!road.isActive || (road.latA != null && road.lngA != null && road.latB != null && road.lngB != null)) {
                        road
                    } else {
                        val a = if (road.latA == null || road.lngA == null) {
                            geocodeSemaphore.withPermit {
                                geocodeRoughCoordinates(context, road.pointA, true, biasLat, biasLng, personalApiKey)
                            }
                        } else null
                        val b = if (road.latB == null || road.lngB == null) {
                            geocodeSemaphore.withPermit {
                                geocodeRoughCoordinates(context, road.pointB, true, biasLat, biasLng, personalApiKey)
                            }
                        } else null
                        road.copy(
                            latA = road.latA ?: a?.first,
                            lngA = road.lngA ?: a?.second,
                            latB = road.latB ?: b?.first,
                            lngB = road.lngB ?: b?.second
                        )
                    }
                }
            }

            resolvedStops = stopJobs.awaitAll()
            resolvedIcyRoads = icyJobs.awaitAll()
        }

        val unfoundStops = resolvedStops.filter { !it.isAddressFound || it.latitude == null || it.longitude == null }
        val foundStops = resolvedStops.filter { it.isAddressFound && it.latitude != null && it.longitude != null }

        if (foundStops.isEmpty()) {
            val allUnfound = unfoundStops.mapIndexed { idx, s ->
                OptimizedStopOutput(
                    stopId = s.id,
                    orderIndex = idx,
                    latitude = null,
                    longitude = null,
                    isAddressFound = false,
                    iceWarning = RoadRoutingEngine.findStopIcyWarning(s, resolvedIcyRoads)
                )
            }
            return RouteOptimizationResult(
                orderedStops = allUnfound,
                startLat = resolvedStartLat,
                startLng = resolvedStartLng,
                endLat = resolvedEndLat,
                endLng = resolvedEndLng,
                estimatedDriveMinutes = 0,
                summary = "${unfoundStops.size} fermate non localizzate: posizionale manualmente sulla mappa.",
                mapsSources = emptyList(),
                usedOnlineAi = false,
                routePolyline = emptyList()
            )
        }

        val startPair = if (resolvedStartLat != null && resolvedStartLng != null) {
            resolvedStartLat to resolvedStartLng
        } else null
        val endPair = if (resolvedEndLat != null && resolvedEndLng != null) {
            resolvedEndLat to resolvedEndLng
        } else null
        val hasStart = startPair != null
        val hasEnd = endPair != null

        val matrixNodes = buildList {
            if (startPair != null) add(startPair)
            foundStops.forEach { s ->
                val lat = s.latitude
                val lng = s.longitude
                if (lat != null && lng != null) add(lat to lng)
            }
            if (endPair != null) add(endPair)
        }

        val osrmMatrix = RoadRoutingEngine.fetchOsrmTable(matrixNodes)
        val costMatrix = if (osrmMatrix != null) {
            RoadRoutingEngine.buildOnlineCostMatrix(matrixNodes, osrmMatrix, resolvedIcyRoads)
        } else {
            RoadRoutingEngine.buildOfflineCostMatrix(matrixNodes, resolvedIcyRoads)
        }

        val orderIndices = RoadRoutingEngine.solveOptimalStopOrder(
            stopCount = foundStops.size,
            hasStart = hasStart,
            hasEnd = hasEnd,
            costMatrix = costMatrix
        )
        val orderedFound = orderIndices.map { foundStops[it] }

        val orderedWaypoints = buildList {
            if (startPair != null) add(startPair)
            orderedFound.forEach { s ->
                val lat = s.latitude
                val lng = s.longitude
                if (lat != null && lng != null) add(lat to lng)
            }
            if (endPair != null) add(endPair)
        }

        val osrmRoute = RoadRoutingEngine.fetchOsrmRoutePolyline(
            waypoints = orderedWaypoints,
            icyRoads = resolvedIcyRoads,
            context = context
        )
        val finalPolyline = osrmRoute?.polyline
            ?: RoadRoutingEngine.buildOfflineRoutePolyline(orderedWaypoints, resolvedIcyRoads, context)

        var fallbackKm = 0.0
        var fallbackMin = 0.0
        for (i in 0 until orderedWaypoints.size - 1) {
            val km = RoadRoutingEngine.manhattanRoadKm(
                orderedWaypoints[i].first, orderedWaypoints[i].second,
                orderedWaypoints[i + 1].first, orderedWaypoints[i + 1].second
            )
            fallbackKm += km
            fallbackMin += RoadRoutingEngine.estimateHopMinutes(km)
        }

        val totalKm = osrmRoute?.distanceKm ?: fallbackKm
        val driveMinutes = (osrmRoute?.durationMinutes ?: fallbackMin.toInt())
            .coerceAtLeast((orderedFound.size * 2).coerceAtLeast(1))

        val finalOutputs = (unfoundStops + orderedFound).mapIndexed { idx, s ->
            OptimizedStopOutput(
                stopId = s.id,
                orderIndex = idx,
                latitude = s.latitude,
                longitude = s.longitude,
                isAddressFound = s.isAddressFound && s.latitude != null && s.longitude != null,
                iceWarning = RoadRoutingEngine.findStopIcyWarning(s, resolvedIcyRoads)
            )
        }

        val activeIcyCount = resolvedIcyRoads.count { it.isActive }
        val modeLabel = if (osrmRoute != null) "strade reali OSRM" else "stima stradale"
        val icyNote = if (activeIcyCount > 0) " • $activeIcyCount tratte bloccate aggirate" else ""
        val summary = if (unfoundStops.isNotEmpty()) {
            "Giro ottimizzato ($modeLabel: ${String.format(Locale.ITALIAN, "%.1f", totalKm)} km, ~$driveMinutes min guida$icyNote). ${unfoundStops.size} fermate in cima da piazzare."
        } else {
            "Giro più veloce e breve ($modeLabel): ${String.format(Locale.ITALIAN, "%.1f", totalKm)} km, ~$driveMinutes min guida$icyNote."
        }

        return RouteOptimizationResult(
            orderedStops = finalOutputs,
            startLat = resolvedStartLat,
            startLng = resolvedStartLng,
            endLat = resolvedEndLat,
            endLng = resolvedEndLng,
            estimatedDriveMinutes = driveMinutes,
            summary = summary,
            mapsSources = emptyList(),
            usedOnlineAi = false,
            routePolyline = finalPolyline
        )
    }

    suspend fun geocodeSingleAddress(
        address: String,
        nearLat: Double?,
        nearLng: Double?,
        personalApiKey: String = "",
        context: Context? = null
    ): Pair<Double, Double>? {
        val normalizedKey = geocodeCacheKey(address)
        if (normalizedKey.isBlank()) return null
        geocodeCache.get(normalizedKey)?.let { return it }
        if (personalApiKey.isBlank()) return null

        val nearHint = if (nearLat != null && nearLng != null) {
            " (vicino ${String.format(Locale.US, "%.2f,%.2f", nearLat, nearLng)})"
        } else ""
        val cleanAddr = RoadRoutingEngine.normalizeItalianAddress(address).ifBlank { address.trim() }
        val prompt = "Coord lat/lng per indirizzo IT$nearHint: \"$cleanAddr\""

        val raw = callPersonalGeminiJson(
            apiKey = personalApiKey,
            promptText = prompt,
            bitmap = null,
            responseSchema = geocodeResponseSchemaJson,
            maxOutputTokens = 64,
            primaryThinkingBudget = 0
        )
        val json = extractJsonObject(raw) ?: return null
        if (!json.optBoolean("found", false) || json.isNull("lat") || json.isNull("lng")) return null
        val lat = json.optDouble("lat")
        val lng = json.optDouble("lng")
        return if (!lat.isNaN() && !lng.isNaN()) {
            val pair = lat to lng
            geocodeCache.put(normalizedKey, pair)
            saveGeocodeToDisk(context, normalizedKey, pair)
            pair
        } else null
    }

    /**
     * Token-free hierarchical geocoder:
     * 1. Persistent disk & in-memory LRU cache.
     * 2. Android native Geocoder with normalized Italian address (0 AI tokens).
     * 3. OpenStreetMap Nominatim with viewbox bias (0 AI tokens).
     * 4. Personal Gemini API key fallback ONLY if user configured one & steps 1-3 found nothing.
     */
    @Suppress("DEPRECATION")
    suspend fun geocodeRoughCoordinates(
        context: Context,
        address: String,
        isOnline: Boolean,
        nearLat: Double?,
        nearLng: Double?,
        personalApiKey: String = ""
    ): Pair<Double, Double>? {
        loadGeocodeDiskCacheIfNeeded(context)
        val normalizedKey = geocodeCacheKey(address)
        if (normalizedKey.length < 4) return null
        geocodeCache.get(normalizedKey)?.let { return it }
        if (!isOnline) return null

        val cleanQuery = RoadRoutingEngine.normalizeItalianAddress(address).ifBlank { address.trim() }

        val nativeResult: Pair<Double, Double>? = try {
            if (Geocoder.isPresent()) {
                val geocoder = Geocoder(context, Locale.ITALY)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    withTimeout(4_000L) {
                        suspendCancellableCoroutine { cont ->
                            try {
                                geocoder.getFromLocationName(cleanQuery, 1) { results ->
                                    val first = results.firstOrNull()
                                    if (cont.isActive) {
                                        cont.resume(first?.let { it.latitude to it.longitude })
                                    }
                                }
                            } catch (_: Exception) {
                                if (cont.isActive) cont.resume(null)
                            }
                        }
                    }
                } else {
                    withTimeout(4_000L) {
                        withContext(Dispatchers.IO) {
                            val list = geocoder.getFromLocationName(cleanQuery, 1)
                            list?.firstOrNull()?.let { it.latitude to it.longitude }
                        }
                    }
                }
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        if (nativeResult != null) {
            geocodeCache.put(normalizedKey, nativeResult)
            saveGeocodeToDisk(context, normalizedKey, nativeResult)
            return nativeResult
        }

        val nominatimResult = try {
            withTimeout(5_000L) {
                RoadRoutingEngine.geocodeWithNominatim(cleanQuery, nearLat, nearLng)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (nominatimResult != null) {
            geocodeCache.put(normalizedKey, nominatimResult)
            saveGeocodeToDisk(context, normalizedKey, nominatimResult)
            return nominatimResult
        }

        if (personalApiKey.isBlank()) return null

        return try {
            geocodeSingleAddress(address, nearLat, nearLng, personalApiKey, context)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    fun optimizeRouteOffline(
        startLat: Double?,
        startLng: Double?,
        endLat: Double?,
        endLng: Double?,
        stops: List<DeliveryStopEntity>,
        icyRoads: List<IcyRoadEntity>,
        context: Context? = null
    ): RouteOptimizationResult {
        val unfound = stops.filter { !it.isAddressFound || it.latitude == null || it.longitude == null }
        val found = stops.filter { it.isAddressFound && it.latitude != null && it.longitude != null }

        if (found.isEmpty()) {
            val allUnfound = unfound.mapIndexed { idx, s ->
                OptimizedStopOutput(
                    stopId = s.id,
                    orderIndex = idx,
                    latitude = s.latitude,
                    longitude = s.longitude,
                    isAddressFound = false,
                    iceWarning = RoadRoutingEngine.findStopIcyWarning(s, icyRoads)
                )
            }
            return RouteOptimizationResult(
                orderedStops = allUnfound,
                startLat = startLat,
                startLng = startLng,
                endLat = endLat,
                endLng = endLng,
                estimatedDriveMinutes = 0,
                summary = if (unfound.isNotEmpty()) {
                    "Ottimizzazione offline: ${unfound.size} fermate da posizionare sulla mappa."
                } else {
                    "Nessuna fermata da ottimizzare."
                },
                mapsSources = emptyList(),
                usedOnlineAi = false,
                routePolyline = emptyList()
            )
        }

        val startPair = if (startLat != null && startLng != null) startLat to startLng else null
        val endPair = if (endLat != null && endLng != null) endLat to endLng else null
        val hasStart = startPair != null
        val hasEnd = endPair != null
        val matrixNodes = buildList {
            if (startPair != null) add(startPair)
            found.forEach { s ->
                val lat = s.latitude
                val lng = s.longitude
                if (lat != null && lng != null) add(lat to lng)
            }
            if (endPair != null) add(endPair)
        }

        val costMatrix = RoadRoutingEngine.buildOfflineCostMatrix(matrixNodes, icyRoads)
        val orderIndices = RoadRoutingEngine.solveOptimalStopOrder(
            stopCount = found.size,
            hasStart = hasStart,
            hasEnd = hasEnd,
            costMatrix = costMatrix
        )
        val orderedFound = orderIndices.map { found[it] }

        val waypoints = buildList {
            if (startPair != null) add(startPair)
            orderedFound.forEach { s ->
                val lat = s.latitude
                val lng = s.longitude
                if (lat != null && lng != null) add(lat to lng)
            }
            if (endPair != null) add(endPair)
        }

        val offlinePolyline = RoadRoutingEngine.buildOfflineRoutePolyline(waypoints, icyRoads, context)

        var totalKm = 0.0
        var totalMinutes = 0.0
        for (i in 0 until waypoints.size - 1) {
            val km = RoadRoutingEngine.manhattanRoadKm(
                waypoints[i].first, waypoints[i].second,
                waypoints[i + 1].first, waypoints[i + 1].second
            )
            totalKm += km
            totalMinutes += RoadRoutingEngine.estimateHopMinutes(km)
        }

        val allOrdered = (unfound + orderedFound).mapIndexed { index, stop ->
            OptimizedStopOutput(
                stopId = stop.id,
                orderIndex = index,
                latitude = stop.latitude,
                longitude = stop.longitude,
                isAddressFound = stop.isAddressFound && stop.latitude != null && stop.longitude != null,
                iceWarning = RoadRoutingEngine.findStopIcyWarning(stop, icyRoads)
            )
        }

        val driveMinutes = totalMinutes.toInt().coerceAtLeast((orderedFound.size * 2).coerceAtLeast(1))
        val activeIcyCount = icyRoads.count { it.isActive }
        val icyNote = if (activeIcyCount > 0) " • $activeIcyCount tratte bloccate aggirate" else ""

        return RouteOptimizationResult(
            orderedStops = allOrdered,
            startLat = startLat,
            startLng = startLng,
            endLat = endLat,
            endLng = endLng,
            estimatedDriveMinutes = driveMinutes,
            summary = if (unfound.isNotEmpty()) {
                "Offline (${String.format(Locale.ITALIAN, "%.1f", totalKm)} km, ~$driveMinutes min$icyNote). ${unfound.size} fermate in cima da verificare."
            } else {
                "Giro offline ottimizzato (${String.format(Locale.ITALIAN, "%.1f", totalKm)} km, ~$driveMinutes min guida$icyNote)."
            },
            mapsSources = emptyList(),
            usedOnlineAi = false,
            routePolyline = offlinePolyline
        )
    }

    private fun extractJsonObject(text: String): JSONObject? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start == -1 || end <= start) return null
        return try {
            JSONObject(text.substring(start, end + 1))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse JSON from response", e)
            null
        }
    }

    private fun scaleBitmapIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxSide.toFloat()
        return bitmap.scale(
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    companion object {
        fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6371.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2.0) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2.0)
            return 2 * r * atan2(sqrt(a), sqrt(1 - a))
        }
    }
}
