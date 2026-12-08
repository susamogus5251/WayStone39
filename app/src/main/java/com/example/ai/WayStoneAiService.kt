package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.location.Geocoder
import android.os.Build
import android.util.Log
import android.util.LruCache
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.IcyRoadEntity
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.LatLng
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.ToolConfig
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.retrievalConfig
import com.google.firebase.ai.type.thinkingConfig
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "WayStoneAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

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
    val usedOnlineAi: Boolean
)

class WayStoneAiService {

    private val labelSchema = Schema.obj(
        properties = mapOf(
            "code39" to Schema.string(description = "13-character alphanumeric CODE39 tracking code (uppercase, valid chars 0-9 A-Z - . $ / + %). Empty if none."),
            "ambiguous" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "index" to Schema.integer(description = "0-based index in the 13-character code"),
                        "alternatives" to Schema.string(description = "Slash-separated possible characters e.g. 0/O or 1/I")
                    )
                ),
                description = "Characters in code39 that look damaged or ambiguous"
            ),
            "parcelType" to Schema.enumeration(
                values = listOf("PACCO", "RACCOMANDATA"),
                description = "Whether the label is a parcel (PACCO) or registered letter/document (RACCOMANDATA)"
            ),
            "address" to Schema.string(description = "Clean Italian delivery street address with street number, postal code, and city if visible"),
            "recipientName" to Schema.string(description = "Recipient full name or company name if visible"),
            "phoneNumber" to Schema.string(description = "Customer phone number if visible, else empty string"),
            "details" to Schema.string(
                description = "ONLY real delivery instructions for the courier (e.g. intercom/citofono, floor/piano, staircase/scala, apartment/interno, gate code, COD/contrassegno, delivery notes). Empty string if none. NEVER include package weight/dimensions (e.g. 1470 g, 2 kg), dates (e.g. MER 21-OCT), bay/line/sorting/hub codes (e.g. 15B, LIN8, 29-PB_Prg2_P-x1-B5), or carrier metadata."
            )
        ),
        optionalProperties = listOf("ambiguous", "recipientName", "phoneNumber", "details")
    )

    private fun createLabelModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = labelSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryLabelModel by lazy {
        createLabelModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackLabelModel by lazy {
        createLabelModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private val offlineRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val geocodeCache = LruCache<String, Pair<Double, Double>>(200)
    private val mapsModelCache = LruCache<String, GenerativeModel>(16)

    private fun getOrCreateMapsModel(
        modelName: String,
        level: ThinkingLevel,
        nearLat: Double?,
        nearLng: Double?
    ): GenerativeModel {
        val latBucket = nearLat?.let { (it * 10.0).toInt() }
        val lngBucket = nearLng?.let { (it * 10.0).toInt() }
        val key = "$modelName:$level:$latBucket:$lngBucket"
        mapsModelCache.get(key)?.let { return it }

        val toolConfig = if (nearLat != null && nearLng != null) {
            ToolConfig(
                retrievalConfig = retrievalConfig {
                    latLng = LatLng(latitude = nearLat, longitude = nearLng)
                    languageCode = "it-IT"
                }
            )
        } else {
            ToolConfig(
                retrievalConfig = retrievalConfig {
                    languageCode = "it-IT"
                }
            )
        }
        return Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            toolConfig = toolConfig,
            tools = listOf(Tool.googleMaps())
        ).also { mapsModelCache.put(key, it) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; failing over to flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model transient error; failing over to flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun analyzeLabelImage(bitmap: Bitmap, isOnline: Boolean): LabelScanResult {
        if (!isOnline) {
            return analyzeLabelOffline(bitmap)
        }
        val scaled = scaleBitmapIfNeeded(bitmap, maxDim = 1152)
        val prompt = content {
            image(scaled)
            text(
                """
                Analizza questa foto di un'etichetta postale o corriere italiano (o di un codice a barre danneggiato).
                Estrai con la massima precisione:
                1. Il codice CODE39 alfanumerico di 13 caratteri più probabile (caratteri validi: 0-9, A-Z, -, ., $, /, +, %, spazio). Se ci sono caratteri danneggiati o ambigui (es. 0 vs O, 1 vs I, 5 vs S, 8 vs B), ricostruisci il valore più probabile e segnala gli indici ambigui.
                2. Classifica se è una RACCOMANDATA (es. scritte Raccomandata, A.R., Atti Giudiziari, Posta registrata, busta sottile/codici R/AG) oppure un PACCO.
                3. L'indirizzo di consegna completo (via/piazza, numero civico, CAP, città) verificando che sia leggibile e pulito.
                4. Il nome del destinatario, l'eventuale numero di telefono (solo se realmente presente sull'etichetta, altrimenti stringa vuota) e i SOLI dettagli utili al corriere per la consegna (citofono, campanello, scala, piano, interno, codice cancello, contrassegno, note come "lasciare in portineria" o "suonare a..."). NON inserire mai nei dettagli peso o dimensioni del pacco (es. "1470 g", "2 kg"), date/turni (es. "MER 21-OCT"), codici di baia, linea, hub o smistamento (es. "15B", "LIN8", "29-PB_Prg2_P-x1-B5") o codici interni di servizio: se non ci sono reali indicazioni di consegna, lascia stringa vuota.
                """.trimIndent()
            )
        }

        val jsonText = runWithFallback(primaryLabelModel, fallbackLabelModel) { model ->
            val sb = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                sb.append(chunk.text.orEmpty())
            }
            sb.toString()
        }
        if (jsonText.isBlank()) {
            throw IllegalStateException("Risposta AI vuota durante l'analisi dell'etichetta.")
        }
        val obj = JSONObject(jsonText)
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
                .addOnSuccessListener { result -> cont.resume(result.text) }
                .addOnFailureListener { exc -> cont.resumeWithException(exc) }
        }
        return parseTextOffline(rawText)
    }

    fun parseTextOffline(rawText: String): LabelScanResult {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val upperAll = rawText.uppercase(Locale.ITALIAN)

        // 1. Classify PACCO vs RACCOMANDATA
        val isRaccomandata = listOf(
            "RACCOMANDATA", "RACC.", "A.R.", "A/R", "ATTI GIUDIZIARI",
            "AVVISO DI RICEVIMENTO", "POSTA1", "POSTA4", "AG "
        ).any { it in upperAll }
        val parcelType = if (isRaccomandata) "RACCOMANDATA" else "PACCO"

        // 2. Find 13-char CODE39 candidate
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

        // 3. Detect Italian Phone Number
        val phoneRegex = Regex("(?:\\+39|0039)?\\s*(?:3\\d{2}|0\\d{1,3})[\\s\\-\\.]?\\d{3,4}[\\s\\-\\.]?\\d{3,4}")
        val detectedPhone = phoneRegex.find(rawText)?.value?.replace(Regex("\\s+"), " ")?.trim() ?: ""

        // 4. Detect Italian Address
        val streetRegex = Regex(
            "(?i)\\b(via|viale|v\\.le|piazza|p\\.zza|corso|c\\.so|strada|vicolo|largo|piazzale|lungo|localita|località|frazione|borgata|contrada)\\b.*"
        )
        val capRegex = Regex("\\b\\d{5}\\s+[A-Za-zÀ-ÿ'\\s]{2,}")
        val addressLines = mutableListOf<String>()
        lines.forEachIndexed { i, line ->
            if (streetRegex.containsMatchIn(line)) {
                addressLines.add(line)
                val next = lines.getOrNull(i + 1)
                if (next != null && capRegex.containsMatchIn(next)) {
                    addressLines.add(next)
                }
            } else if (addressLines.isEmpty() && capRegex.containsMatchIn(line)) {
                addressLines.add(line)
            }
        }
        val detectedAddress = addressLines.distinct().joinToString(", ").trim()

        // 5. Recipient Name (heuristic: first clean alphabetic line before address)
        val recipient = lines.firstOrNull { line ->
            !streetRegex.containsMatchIn(line) &&
                !capRegex.containsMatchIn(line) &&
                line != best13 &&
                !line.contains("MITTENTE", ignoreCase = true) &&
                !line.contains("RACCOMANDATA", ignoreCase = true) &&
                line.count { it.isLetter() } >= 4 &&
                line.count { it.isDigit() } <= 2
        }?.trim() ?: ""

        // 6. Details (only genuine delivery instructions, never weights/dates/sorting codes)
        val detailKeywords = listOf(
            "CITOFONO", "CAMPANELLO", "PIANO", "SCALA", "INTERNO", "INT.",
            "CANCELLO", "PORTINERIA", "CUSTODE", "CONTRASSEGNO", "INDICAZIONI",
            "NOTE", "LASCIARE", "CONSEGNARE", "CHIAMARE", "SUONARE",
            "PALAZZINA", "CORTILE", "PRESSO", "C/O", "ORARIO"
        )
        val rawDetails = lines.filter { l ->
            detailKeywords.any { k -> l.contains(k, ignoreCase = true) }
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

        // Pure weight / package dimensions (e.g. "1470 g", "1.5 kg", "30x20x10 cm")
        if (Regex("^\\d+(?:[.,]\\d+)?\\s*(?:G|GR|GRAMMI|KG|LB|OZ|CM|MM|M)$").matches(upper)) return true
        if (Regex("^\\d+(?:[.,]\\d+)?\\s*[X×]\\s*\\d+(?:[.,]\\d+)?(?:\\s*[X×]\\s*\\d+(?:[.,]\\d+)?)?(?:\\s*(?:CM|MM))?$").matches(upper)) return true
        if (Regex("^(?:PESO|WEIGHT|WT)[:\\s]*\\d+(?:[.,]\\d+)?\\s*(?:G|GR|KG|LB)?$").matches(upper)) return true

        // Logistics date / shift stamps (e.g. "MER 21-OCT", "21-OCT", "VEN 14/11")
        if (Regex("^(?:LUN|MAR|MER|GIO|VEN|SAB|DOM|MON|TUE|WED|THU|FRI|SAT|SUN)\\s+\\d{1,2}[-/][A-Z0-9]{2,4}(?:[-/]\\d{2,4})?$").matches(upper)) return true
        if (Regex("^\\d{1,2}[-/](?:GEN|FEB|MAR|APR|MAG|GIU|LUG|AGO|SET|OTT|NOV|DIC|JAN|MAY|JUN|JUL|AUG|SEP|OCT|DEC)(?:[-/]\\d{2,4})?$").matches(upper)) return true

        // Routing / sorting / hub / bay / line codes (e.g. "15B", "LIN8", "29-PB_Prg2_P-x1-B5")
        if (upper.contains('_') && !upper.contains(' ')) return true
        if (Regex("^[A-Z0-9]{1,6}(?:[-_][A-Z0-9]{1,8}){2,}$").matches(upper)) return true
        if (Regex("^\\d{1,3}[A-Z]{1,3}$").matches(upper)) return true
        if (Regex("^(?:LIN|LINEA|BAY|BAIA|HUB|PRG|SORT|DEP|ZONA|ZONE|TRK|BOX|PLT|COLLO|COLLI)[-_: ]*\\d{1,4}[A-Z]?$").matches(upper)) return true
        if (Regex("^[A-Z]{2,5}\\d{1,4}[A-Z]?$").matches(upper) && !upper.startsWith("INT")) return true

        return false
    }

    suspend fun optimizeRoute(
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
        userLng: Double?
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
                usedOnlineAi = false
            )
        }

        if (!isOnline) {
            return optimizeRouteOffline(
                startLat = startLat ?: userLat,
                startLng = startLng ?: userLng,
                endLat = endLat,
                endLng = endLng,
                stops = stops,
                icyRoads = icyRoads
            )
        }

        val nearLat = startLat ?: userLat ?: stops.firstNotNullOfOrNull { it.latitude }
        val nearLng = startLng ?: userLng ?: stops.firstNotNullOfOrNull { it.longitude }
        val primaryMapsModel = getOrCreateMapsModel("gemini-4-hydrogen", ThinkingLevel.LOW, nearLat, nearLng)
        val fallbackMapsModel = getOrCreateMapsModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, nearLat, nearLng)

        val stopsInput = stops.joinToString("\n") { s ->
            val coordInfo = if (s.latitude != null && s.longitude != null) {
                " [coordinate già fissate dall'utente: ${s.latitude}, ${s.longitude}]"
            } else {
                ""
            }
            "- ID=${s.id} | Indirizzo=\"${s.address}\" | StatoConsegnato=${s.isDelivered}$coordInfo"
        }

        val icyInput = if (icyRoads.isEmpty()) {
            "Nessuna strada bloccata/da evitare segnalata."
        } else {
            icyRoads.joinToString("\n") { r ->
                "- EVITARE TRATTO BLOCCATO: Da \"${r.pointA}\" A \"${r.pointB}\"" +
                    (if (r.notes.isNotBlank()) " (${r.notes})" else "")
            }
        }

        val prompt = """
            Sei l'agente AI di ottimizzazione percorsi per corrieri WayStone39.
            Usa Google Maps per verificare gli indirizzi, ottenere le coordinate reali (lat, lng) in Italia/Europa e ordinare le fermate in modo ottimale.

            PUNTO DI PARTENZA: "${startAddress.ifBlank { "Posizione attuale corriere" }}" ${if (startLat != null && startLng != null) "($startLat, $startLng)" else ""}
            PUNTO DI ARRIVO: "${endAddress.ifBlank { startAddress.ifBlank { "Fine giro" } }}" ${if (endLat != null && endLng != null) "($endLat, $endLng)" else ""}

            STRADE BLOCCATE / TRATTI DA EVITARE RIGOROSAMENTE:
            $icyInput

            FERMATE DA ORDINARE:
            $stopsInput

            REGOLE OBBLIGATORIE:
            1. Se una fermata ha già coordinate fissate dall'utente, mantienile e considerala TROVATA (`found: true`).
            2. Per le altre fermate, cerca l'indirizzo su Google Maps. Se l'indirizzo è inesistente, vago o non localizzabile, imposta `found: false` e `lat: null, lng: null`.
            3. Ordina prima le fermate con `found: false` (in cima per permettere la correzione manuale) oppure ordinale tutte inserendo un `orderIndex` progressivo da 0 a N-1 ottimizzato per evitare le strade bloccate/da evitare.
            4. Calcola il tempo stimato di guida totale in minuti (`estimatedDriveMinutes`).
            5. Se una fermata si trova vicino o dentro un tratto bloccato/da evitare in blacklist, compila `iceWarning` in italiano.
            6. Rispondi SOLO con un JSON valido racchiuso in un blocco singolo (senza testo extra) con questa struttura esatta:
            {
              "startLat": 45.0,
              "startLng": 7.6,
              "endLat": 45.0,
              "endLng": 7.6,
              "estimatedDriveMinutes": 35,
              "summary": "Breve riepilogo in italiano del percorso e delle strade bloccate/da evitare aggirate",
              "stops": [
                {
                  "stopId": 1,
                  "orderIndex": 0,
                  "lat": 45.0703,
                  "lng": 7.6869,
                  "found": true,
                  "normalizedAddress": "Via Roma 10, Torino",
                  "iceWarning": ""
                }
              ]
            }
        """.trimIndent()

        val response = runWithFallback(primaryMapsModel, fallbackMapsModel) { model ->
            model.generateContent(prompt)
        }
        val rawText = response.text.orEmpty()
        val groundingSources = response.candidates.firstOrNull()
            ?.groundingMetadata
            ?.groundingChunks
            ?.mapNotNull { chunk ->
                val maps = chunk.maps ?: return@mapNotNull null
                MapsSourceLink(
                    title = maps.title ?: "Google Maps",
                    uri = maps.uri ?: "",
                    placeId = maps.placeId ?: ""
                )
            }
            ?.filter { it.uri.isNotBlank() }
            ?: emptyList()

        val jsonObj = extractJsonObject(rawText)
            ?: return optimizeRouteOffline(
                startLat = startLat ?: userLat,
                startLng = startLng ?: userLng,
                endLat = endLat,
                endLng = endLng,
                stops = stops,
                icyRoads = icyRoads
            ).copy(mapsSources = groundingSources)

        val parsedStopsArr = jsonObj.optJSONArray("stops") ?: JSONArray()
        val outputById = mutableMapOf<Long, OptimizedStopOutput>()
        for (i in 0 until parsedStopsArr.length()) {
            val item = parsedStopsArr.optJSONObject(i) ?: continue
            val stopId = item.optLong("stopId", -1L)
            val original = stops.firstOrNull { it.id == stopId } ?: continue
            val lat = if (item.isNull("lat")) original.latitude else item.optDouble("lat").takeIf { !it.isNaN() }
            val lng = if (item.isNull("lng")) original.longitude else item.optDouble("lng").takeIf { !it.isNaN() }
            val found = item.optBoolean("found", lat != null && lng != null) ||
                (original.latitude != null && original.longitude != null)
            outputById[stopId] = OptimizedStopOutput(
                stopId = stopId,
                orderIndex = item.optInt("orderIndex", i),
                latitude = original.latitude ?: lat,
                longitude = original.longitude ?: lng,
                isAddressFound = found && ((original.latitude ?: lat) != null),
                iceWarning = item.optString("iceWarning", "").trim(),
                normalizedAddress = item.optString("normalizedAddress", "").takeIf { it.isNotBlank() }
            )
        }

        // Ensure every stop is included
        val finalStops = stops.mapIndexed { idx, s ->
            outputById[s.id] ?: OptimizedStopOutput(
                stopId = s.id,
                orderIndex = idx + 100,
                latitude = s.latitude,
                longitude = s.longitude,
                isAddressFound = s.isAddressFound && s.latitude != null
            )
        }.sortedWith(compareBy<OptimizedStopOutput> { it.isAddressFound }.thenBy { it.orderIndex })
            .mapIndexed { idx, out -> out.copy(orderIndex = idx) }

        return RouteOptimizationResult(
            orderedStops = finalStops,
            startLat = jsonObj.optDouble("startLat").takeIf { !it.isNaN() } ?: startLat,
            startLng = jsonObj.optDouble("startLng").takeIf { !it.isNaN() } ?: startLng,
            endLat = jsonObj.optDouble("endLat").takeIf { !it.isNaN() } ?: endLat,
            endLng = jsonObj.optDouble("endLng").takeIf { !it.isNaN() } ?: endLng,
            estimatedDriveMinutes = jsonObj.optInt("estimatedDriveMinutes", (finalStops.size * 5).coerceAtLeast(10)),
            summary = jsonObj.optString("summary", "Itinerario ottimizzato con Google Maps."),
            mapsSources = groundingSources,
            usedOnlineAi = true
        )
    }

    suspend fun geocodeSingleAddress(
        address: String,
        nearLat: Double?,
        nearLng: Double?
    ): Pair<Double, Double>? {
        val normalizedKey = address.trim().lowercase(Locale.ITALIAN).replace(Regex("\\s+"), " ")
        if (normalizedKey.isBlank()) return null
        geocodeCache.get(normalizedKey)?.let { return it }

        val model = getOrCreateMapsModel("gemini-4-hydrogen", ThinkingLevel.MINIMAL, nearLat, nearLng)
        val fallback = getOrCreateMapsModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, nearLat, nearLng)
        val prompt = """
            Trova le coordinate geografiche esatte (latitudine e longitudine) su Google Maps per questo indirizzo: "$address".
            Rispondi SOLO con JSON: {"found": true, "lat": 45.0, "lng": 7.6} oppure {"found": false, "lat": null, "lng": null}.
        """.trimIndent()
        val resp = runWithFallback(model, fallback) { it.generateContent(prompt) }
        val json = extractJsonObject(resp.text.orEmpty()) ?: return null
        if (!json.optBoolean("found", false) || json.isNull("lat") || json.isNull("lng")) return null
        val lat = json.optDouble("lat")
        val lng = json.optDouble("lng")
        return if (!lat.isNaN() && !lng.isNaN()) {
            val pair = lat to lng
            geocodeCache.put(normalizedKey, pair)
            pair
        } else null
    }

    /**
     * Ultra-lightweight rough geocoding optimized for battery and mobile data:
     * 1. Checks in-memory LRU cache.
     * 2. Uses Android's native Geocoder (compact RPC, zero AI token usage).
     * 3. Falls back to Gemini Maps lookup only if online & Geocoder returned nothing.
     */
    @Suppress("DEPRECATION")
    suspend fun geocodeRoughCoordinates(
        context: Context,
        address: String,
        isOnline: Boolean,
        nearLat: Double?,
        nearLng: Double?
    ): Pair<Double, Double>? {
        val normalizedKey = address.trim().lowercase(Locale.ITALIAN).replace(Regex("\\s+"), " ")
        if (normalizedKey.length < 4) return null
        geocodeCache.get(normalizedKey)?.let { return it }
        if (!isOnline) return null

        val nativeResult: Pair<Double, Double>? = try {
            if (Geocoder.isPresent()) {
                val geocoder = Geocoder(context, Locale.ITALY)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    withTimeout(4_500L) {
                        suspendCancellableCoroutine { cont ->
                            try {
                                geocoder.getFromLocationName(address, 1) { results ->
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
                    withTimeout(4_500L) {
                        withContext(Dispatchers.IO) {
                            val list = geocoder.getFromLocationName(address, 1)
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
            return nativeResult
        }

        return try {
            geocodeSingleAddress(address, nearLat, nearLng)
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
        icyRoads: List<IcyRoadEntity>
    ): RouteOptimizationResult {
        val unfound = stops.filter { !it.isAddressFound || it.latitude == null || it.longitude == null }
        val found = stops.filter { it.isAddressFound && it.latitude != null && it.longitude != null }.toMutableList()

        val orderedFound = mutableListOf<DeliveryStopEntity>()
        var curLat = startLat ?: found.firstOrNull()?.latitude ?: 45.0703
        var curLng = startLng ?: found.firstOrNull()?.longitude ?: 7.6869
        var totalKm = 0.0

        while (found.isNotEmpty()) {
            val next = found.minByOrNull { s ->
                haversineKm(curLat, curLng, s.latitude!!, s.longitude!!)
            }!!
            totalKm += haversineKm(curLat, curLng, next.latitude!!, next.longitude!!)
            curLat = next.latitude!!
            curLng = next.longitude!!
            orderedFound.add(next)
            found.remove(next)
        }
        if (endLat != null && endLng != null && orderedFound.isNotEmpty()) {
            totalKm += haversineKm(curLat, curLng, endLat, endLng)
        }

        val allOrdered = (unfound + orderedFound).mapIndexed { index, stop ->
            val matchingIce = icyRoads.firstOrNull { road ->
                val a = road.pointA.lowercase(Locale.ITALIAN)
                val b = road.pointB.lowercase(Locale.ITALIAN)
                val addr = stop.address.lowercase(Locale.ITALIAN)
                (a.length >= 4 && a in addr) || (b.length >= 4 && b in addr)
            }
            OptimizedStopOutput(
                stopId = stop.id,
                orderIndex = index,
                latitude = stop.latitude,
                longitude = stop.longitude,
                isAddressFound = stop.isAddressFound && stop.latitude != null && stop.longitude != null,
                iceWarning = matchingIce?.let { "Attenzione tratto bloccato/da evitare segnalato: ${it.pointA} → ${it.pointB}" } ?: ""
            )
        }

        val driveMinutes = ((totalKm / 32.0) * 60.0).toInt().coerceAtLeast(if (orderedFound.isEmpty()) 0 else orderedFound.size * 3)
        return RouteOptimizationResult(
            orderedStops = allOrdered,
            startLat = startLat,
            startLng = startLng,
            endLat = endLat,
            endLng = endLng,
            estimatedDriveMinutes = driveMinutes,
            summary = if (unfound.isNotEmpty()) {
                "Ottimizzazione offline completata. ${unfound.size} fermate non trovate in cima alla lista per verifica su mappa."
            } else {
                "Ottimizzazione offline completata (${String.format(Locale.ITALIAN, "%.1f", totalKm)} km stimati)."
            },
            mapsSources = emptyList(),
            usedOnlineAi = false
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
        return Bitmap.createScaledBitmap(
            bitmap,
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
