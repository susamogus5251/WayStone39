package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.util.Base64
import android.util.Log
import android.util.LruCache
import androidx.core.graphics.scale
import com.example.data.local.AddressNormalizer
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.IcyRoadEntity
import com.example.data.local.LearnedAddressEntity
import com.example.util.Code39Encoder
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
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
internal const val GEMINI_PRIMARY_MODEL = "gemini-3.5-flash"
internal const val GEMINI_FALLBACK_MODEL = "gemini-3.5-flash-lite"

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

enum class LiveDetectionKind {
    BARCODE,
    CODE39_TEXT,
    RECIPIENT_ADDR
}

data class LiveBarcodeBox(
    val rawValue: String,
    val format: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val corners: List<Pair<Float, Float>> = emptyList()
)

data class LiveOcrLineBox(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val corners: List<Pair<Float, Float>> = emptyList()
)

data class LiveCameraHighlight(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val corners: List<Pair<Float, Float>> = emptyList(),
    val label: String,
    val value: String,
    val kind: LiveDetectionKind
)

class WayStoneAiService {

    @Volatile private var offlineRecognizerInitialized = false
    @Volatile private var offlineBarcodeInitialized = false

    private val offlineRecognizer by lazy {
        offlineRecognizerInitialized = true
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val offlineBarcodeScanner: BarcodeScanner by lazy {
        offlineBarcodeInitialized = true
        createShippingBarcodeScanner()
    }

    fun close() {
        if (offlineRecognizerInitialized) {
            runCatching { offlineRecognizer.close() }
        }
        if (offlineBarcodeInitialized) {
            runCatching { offlineBarcodeScanner.close() }
        }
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
                    put("description", "Italian delivery recipient address (street/via/piazza/corso, civic number if present, 5-digit CAP, city/province). Always extract the main destination address visible on the label (including unlabeled recipient box or DEST/CONSEGNA/TO/SHIP TO); ignore only boxes explicitly labeled MITTENTE/MITT/FROM/DA/RESO/RETURN/SPEDITORE. Return empty string only if no destination address appears anywhere on the label.")
                })
                put("recipientName", JSONObject().apply {
                    put("type", "STRING")
                    put("description", "Delivery receiver name. Empty if absent; ignore sender names in boxes explicitly labeled MITTENTE/FROM/DA/RESO.")
                })
                put("phoneNumber", JSONObject().apply {
                    put("type", "STRING")
                    put("description", "Receiver phone number; empty if absent or if only toll-free/sender number appears.")
                })
                put("details", JSONObject().apply {
                    put("type", "STRING")
                    put("description", "Useful courier delivery notes for receiver drop-off (citofono, campanello, piano, scala, int, cancello, portineria, custode, contrassegno, orario). Empty if none; ignore sender data, weights, dimensions, dates, bay/line/hub/depot codes, VAT/P.IVA, order/invoice/SKU/tracking numbers, emails, URLs.")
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
        mode: AiCallMode,
        bitmap: Bitmap? = null,
        responseSchema: JSONObject? = null,
        imageMaxDim: Int = 768,
        jpegQuality: Int = 82
    ): String {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) throw MissingPersonalAiKeyException()

        val imageBase64: String? = if (bitmap != null) {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
                throw IllegalStateException("Immagine non disponibile per l'analisi.")
            }
            withContext(Dispatchers.Default) {
                val scaled = scaleBitmapIfNeeded(bitmap, maxDim = imageMaxDim)
                try {
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                } finally {
                    if (scaled !== bitmap && !scaled.isRecycled) {
                        scaled.recycle()
                    }
                }
            }
        } else null

        suspend fun invokeModel(modelName: String, thinkingLevel: String): String = withContext(Dispatchers.IO) {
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

            val genConfig = buildGeminiGenerationConfigJson(
                maxOutputTokens = mode.maxOutputTokens,
                responseSchema = responseSchema,
                useThinkingMode = mode.useThinkingMode,
                thinkingLevel = thinkingLevel
            )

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
                    when {
                        isNonTransientAiKeyHttpError(code, errMsg) -> throw NonTransientAiKeyException(
                            "Chiave Google AI Studio non valida o senza permessi ($code). Verifica nel menu."
                        )
                        code in listOf(400, 404, 408, 429, 500, 502, 503, 504) -> throw TransientAiHttpException(
                            code,
                            errMsg.ifBlank { "Servizio AI temporaneamente non disponibile ($code)." }
                        )
                        else -> throw IllegalStateException("Errore Gemini HTTP $code: ${errMsg.ifBlank { "risposta non valida" }}")
                    }
                }

                val root = JSONObject(body)
                val candidates = root.optJSONArray("candidates") ?: JSONArray()
                val first = candidates.optJSONObject(0)
                val finishReason = first?.optString("finishReason").orEmpty()
                val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
                val contentObj = first?.optJSONObject("content")
                val respParts = contentObj?.optJSONArray("parts") ?: JSONArray()
                val sb = StringBuilder()
                for (i in 0 until respParts.length()) {
                    val part = respParts.optJSONObject(i) ?: continue
                    if (!part.optBoolean("thought", false)) {
                        sb.append(part.optString("text", ""))
                    }
                }
                val text = sb.toString().trim()
                if (text.isBlank()) {
                    val reason = listOf(finishReason, blockReason).firstOrNull { it.isNotBlank() }.orEmpty()
                    val suffix = if (reason.isNotBlank()) " ($reason)" else ""
                    throw IllegalStateException("Risposta AI vuota dal modello $modelName$suffix.")
                }
                if (extractJsonObject(text) == null) {
                    throw IllegalStateException("Formato JSON AI non valido dal modello $modelName.")
                }
                text
            }
        }

        return try {
            withTimeout(mode.primaryTimeoutMs) {
                invokeModel(mode.primaryModel, mode.primaryThinkingLevel)
            }
        } catch (e: NonTransientAiKeyException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Primary personal Gemini call failed (${mode.primaryModel}), trying ${mode.fallbackModel}", e)
            withTimeout(mode.fallbackTimeoutMs) {
                invokeModel(mode.fallbackModel, mode.fallbackThinkingLevel)
            }
        }
    }

    private class NonTransientAiKeyException(message: String) : IllegalStateException(message)
    private class TransientAiHttpException(val statusCode: Int, message: String) : IllegalStateException(message)

    suspend fun analyzeLabelImage(
        bitmap: Bitmap,
        isOnline: Boolean,
        personalApiKey: String = ""
    ): LabelScanResult {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return LabelScanResult(
                code39 = "",
                ambiguousChars = emptyList(),
                parcelType = "PACCO",
                address = "",
                recipientName = "",
                phoneNumber = "",
                details = "",
                usedOnlineAi = isOnline
            )
        }
        if (!isOnline) {
            return analyzeLabelOffline(bitmap)
        }
        if (personalApiKey.isBlank()) {
            throw MissingPersonalAiKeyException()
        }

        val compactPrompt =
            "Estrai etichetta corriere IT in JSON. " +
                "address: estrai SEMPRE l'indirizzo stradale di consegna del destinatario visibile sull'etichetta " +
                "(via/viale/piazza/corso/strada, numero civico se presente, CAP 5 cifre, citta/provincia), " +
                "anche se manca l'intestazione DESTINATARIO o il civico; se ci sono due indirizzi scegli quello di consegna/destinatario e ignora solo MITTENTE/MITT/FROM/DA/RESO/RETURN. " +
                "code39: codice spedizione/barcode (spesso 13 car 0-9 A-Z - . $ / + %, segnala ambigui 0/O 1/I 5/S 8/B). " +
                "parcelType: RACCOMANDATA se Racc/A.R./Atti/AG altrimenti PACCO. " +
                "recipientName: nome destinatario se visibile. phoneNumber: telefono destinatario (no numeri verdi/mittente). " +
                "details: solo note consegna utili (citofono, piano, scala, int, cancello, portineria, contrassegno, orario); " +
                "ignora peso, misure, date, colli, ordine, fattura, P.IVA, CF, codici baia/linea/hub, email, siti."

        val jsonText = callPersonalGeminiJson(
            apiKey = personalApiKey,
            promptText = compactPrompt,
            mode = AiCallMode.FIRST_PASS_LABEL_SCAN,
            bitmap = bitmap,
            responseSchema = labelResponseSchemaJson,
            imageMaxDim = 1280,
            jpegQuality = 88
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

        val initialAiResult = postSanitizeScanResult(
            LabelScanResult(
                code39 = rawCode,
                ambiguousChars = ambiguousList,
                parcelType = obj.optString("parcelType", "PACCO").let {
                    if (it == "RACCOMANDATA") "RACCOMANDATA" else "PACCO"
                },
                address = obj.optString("address", ""),
                recipientName = obj.optString("recipientName", ""),
                phoneNumber = obj.optString("phoneNumber", ""),
                details = obj.optString("details", ""),
                usedOnlineAi = true
            )
        )

        // Zero-token on-device ML Kit safety net: rescue missing/incomplete address or missing barcode
        val aiHasCompleteAddress = hasCompleteStreetAndCap(initialAiResult.address)
        val needsOfflineRescue = initialAiResult.address.isBlank() ||
            !aiHasCompleteAddress ||
            initialAiResult.code39.isBlank()
        if (!needsOfflineRescue) {
            return initialAiResult
        }

        val localFallback = runCatching { analyzeLabelOffline(bitmap) }.getOrNull()
            ?: return initialAiResult

        val rescuedCode = if (initialAiResult.code39.isNotBlank()) {
            initialAiResult.code39
        } else {
            localFallback.code39
        }
        val rescuedAmbiguous = if (initialAiResult.code39.isNotBlank()) {
            initialAiResult.ambiguousChars
        } else {
            localFallback.ambiguousChars
        }
        val rescuedAddress = when {
            initialAiResult.address.isBlank() -> localFallback.address
            !aiHasCompleteAddress && hasCompleteStreetAndCap(localFallback.address) -> localFallback.address
            else -> initialAiResult.address
        }
        val rescuedParcelType = if (initialAiResult.parcelType == "RACCOMANDATA" || localFallback.parcelType == "RACCOMANDATA") {
            "RACCOMANDATA"
        } else {
            "PACCO"
        }

        return postSanitizeScanResult(
            initialAiResult.copy(
                code39 = rescuedCode,
                ambiguousChars = rescuedAmbiguous,
                parcelType = rescuedParcelType,
                address = rescuedAddress,
                recipientName = initialAiResult.recipientName.ifBlank { localFallback.recipientName },
                phoneNumber = initialAiResult.phoneNumber.ifBlank { localFallback.phoneNumber },
                details = initialAiResult.details.ifBlank { localFallback.details },
                usedOnlineAi = true
            )
        )
    }

    /**
     * Deep second-attempt AI analysis & correction pass (the ONLY pass that activates thinking mode):
     * - When [bitmap] is present, sends higher-detail JPEG (1280px, quality 90) with HIGH thinking
     *   and diagnostic hints about what failed or remained unlocated in pass 1.
     * - When [bitmap] is null (manual stop or stop without photo), normalizes and reconstructs
     *   the Italian delivery address from text hints near [nearLat]/[nearLng] using MEDIUM thinking.
     */
    suspend fun recheckLabelOrAddressWithAi(
        bitmap: Bitmap?,
        previousAddress: String = "",
        previousRecipient: String = "",
        previousPhone: String = "",
        previousDetails: String = "",
        previousCode39: String = "",
        isUnlocatedOnMap: Boolean = true,
        nearLat: Double? = null,
        nearLng: Double? = null,
        personalApiKey: String = ""
    ): LabelScanResult {
        if (personalApiKey.isBlank()) {
            throw MissingPersonalAiKeyException()
        }

        val cleanPrevAddr = previousAddress.trim()
            .takeUnless { AddressNormalizer.isPlaceholderAddress(it) }
            .orEmpty()
        val geoHint = if (nearLat != null && nearLng != null) {
            "Zona operativa corrente: vicino lat=${String.format(Locale.US, "%.4f", nearLat)}, lng=${String.format(Locale.US, "%.4f", nearLng)}."
        } else {
            "Paese: Italia."
        }
        val prevContext = buildString {
            if (cleanPrevAddr.isNotBlank()) append("Indirizzo precedente: \"$cleanPrevAddr\". ")
            if (previousRecipient.isNotBlank()) append("Destinatario precedente: \"${previousRecipient.trim()}\". ")
            if (previousPhone.isNotBlank()) append("Tel precedente: \"${previousPhone.trim()}\". ")
            if (previousDetails.isNotBlank()) append("Note precedenti: \"${previousDetails.trim()}\". ")
            if (previousCode39.isNotBlank() && previousCode39 != "0000000000000") {
                append("Codice precedente: \"${previousCode39.trim()}\". ")
            }
        }.trim()

        val failureDiagnosis = when {
            bitmap != null && cleanPrevAddr.isBlank() ->
                "DIAGNOSI: al primo tentativo (OCR o AI) NON è stato rilevato alcun indirizzo di consegna valido. Esamina l'intera foto ad alta risoluzione anche se ruotata, sbiadita o scritta in piccolo."
            bitmap != null && isUnlocatedOnMap ->
                "DIAGNOSI: l'indirizzo estratto al primo tentativo non è stato trovato su mappa. Ricontrolla lettera per lettera via/piazza/corso, numero civico, CAP (5 cifre) e comune nella foto per correggere refusi OCR o troncamenti."
            bitmap != null ->
                "DIAGNOSI: l'utente ha flaggato questa fermata per una verifica approfondita di indirizzo, destinatario, telefono e citofono dalla foto etichetta."
            else ->
                "DIAGNOSI: nessuna foto disponibile. Correggi errori di battitura/OCR, espandi abbreviazioni italiane (es. V.le->Viale, C.so->Corso, P.zza->Piazza), ricostruisci CAP/comune compatibile con la zona e separa eventuali note/citofono in details."
        }

        val prompt = buildString {
            append("SECONDO TENTATIVO AI APPROFONDITO su etichetta corriere IT (JSON). ")
            append(failureDiagnosis).append(' ')
            append(geoHint).append(' ')
            if (prevContext.isNotBlank()) {
                append("Contesto precedente: ").append(prevContext).append(' ')
            }
            append(
                "REGOLA CRITICA: estrai SOLO il vero DESTINATARIO finale (DEST/DESTINATARIO/CONSEGNA A/SHIP TO/DELIVER TO). " +
                    "IGNORA COMPLETAMENTE mittente, reso, magazzino, filiale, hub, corriere, servizio clienti (MITTENTE/MITT/DA/FROM/SPEDITORE/RESO/RETURN/HUB/DEPOSITO). " +
                    "address: indirizzo stradale italiano completo e geocodificabile su mappa (tipo via + nome via + civico + CAP + comune se visibili o deducibili senza inventare civici inesistenti); " +
                    "code39: 13 car se visibili altrimenti conferma codice valido; " +
                    "parcelType: RACCOMANDATA se Racc/A.R./Atti/AG else PACCO; " +
                    "recipientName: SOLO nome destinatario; phoneNumber: SOLO tel destinatario; " +
                    "details: SOLO note utili consegna (citofono, scala, piano, interno, cancello, contrassegno, orario)."
            )
        }

        val recheckMode = if (bitmap != null) {
            AiCallMode.SECOND_ATTEMPT_RECHECK_IMAGE
        } else {
            AiCallMode.SECOND_ATTEMPT_RECHECK_TEXT
        }
        val jsonText = callPersonalGeminiJson(
            apiKey = personalApiKey,
            promptText = prompt,
            mode = recheckMode,
            bitmap = bitmap,
            responseSchema = labelResponseSchemaJson,
            imageMaxDim = 1280,
            jpegQuality = 90
        )
        if (jsonText.isBlank()) {
            throw IllegalStateException("Risposta AI vuota al secondo tentativo.")
        }
        val obj = extractJsonObject(jsonText)
            ?: throw IllegalStateException("Formato risposta AI non valido al secondo tentativo.")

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

        return postSanitizeScanResult(
            LabelScanResult(
                code39 = rawCode,
                ambiguousChars = ambiguousList,
                parcelType = obj.optString("parcelType", "PACCO").let {
                    if (it == "RACCOMANDATA") "RACCOMANDATA" else "PACCO"
                },
                address = obj.optString("address", ""),
                recipientName = obj.optString("recipientName", ""),
                phoneNumber = obj.optString("phoneNumber", ""),
                details = obj.optString("details", ""),
                usedOnlineAi = true
            )
        )
    }

    private suspend fun runSingleOcrPass(bmp: Bitmap): Pair<List<Barcode>, String> = coroutineScope {
        val image = InputImage.fromBitmap(bmp, 0)
        val barcodeDeferred = async {
            runCatching {
                suspendCancellableCoroutine { cont ->
                    offlineBarcodeScanner.process(image)
                        .addOnSuccessListener { barcodes ->
                            if (cont.isActive) cont.resume(barcodes)
                        }
                        .addOnFailureListener {
                            if (cont.isActive) cont.resume(emptyList())
                        }
                }
            }.getOrDefault(emptyList())
        }
        val textDeferred = async {
            runCatching {
                suspendCancellableCoroutine { cont ->
                    offlineRecognizer.process(image)
                        .addOnSuccessListener { result ->
                            val spatial = buildSpatialOcrText(result)
                            if (cont.isActive) cont.resume(spatial.ifBlank { result.text })
                        }
                        .addOnFailureListener { exc ->
                            if (cont.isActive) cont.resumeWithException(exc)
                        }
                }
            }.getOrDefault("")
        }
        barcodeDeferred.await() to textDeferred.await()
    }

    private fun mergeOcrPassResult(barcodes: List<Barcode>, rawText: String): LabelScanResult {
        val parsed = parseTextOffline(rawText)
        val scannedCode = pickBestShippingBarcode(barcodes)
        return if (scannedCode.isNotBlank()) {
            parsed.copy(
                code39 = scannedCode,
                ambiguousChars = emptyList()
            )
        } else {
            parsed
        }
    }

    private fun hasCompleteStreetAndCap(address: String): Boolean {
        if (address.isBlank()) return false
        val hasCap = Regex("\\b\\d{5}\\b").containsMatchIn(address)
        val hasStreet = Regex("(?i)(?:via|viale|piazza|piazzale|corso|strada|vicolo|vico|largo|lungomare|salita|localita|località|frazione|borgo|contrada|v\\.le|p\\.zza|c\\.so|v\\.|str\\.)\\s+[A-Za-zÀ-ÿ]").containsMatchIn(address) ||
            Regex("\\d{1,4}").containsMatchIn(address.substringBefore(','))
        return hasCap && hasStreet
    }

    private fun scoreOfflineResult(result: LabelScanResult, barcodeDetected: Boolean): Int {
        var score = 0
        if (barcodeDetected) score += 120
        else if (result.code39.isNotBlank()) score += 45

        val addr = result.address.trim()
        if (addr.isNotBlank()) score += 60
        if (Regex("\\b\\d{5}\\b").containsMatchIn(addr)) score += 55
        if (Regex("(?:^|\\s|,)\\d{1,4}(?:[/-]?[A-Za-z])?(?:\\s|,|$)").containsMatchIn(addr.substringBefore(','))) {
            score += 35
        }
        if (hasCompleteStreetAndCap(addr)) score += 40
        if (result.recipientName.isNotBlank()) score += 20
        if (result.phoneNumber.isNotBlank()) score += 10
        if (result.details.isNotBlank()) score += 5
        return score
    }

    suspend fun analyzeLabelOffline(bitmap: Bitmap): LabelScanResult = coroutineScope {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return@coroutineScope LabelScanResult(
                code39 = "",
                ambiguousChars = emptyList(),
                parcelType = "PACCO",
                address = "",
                recipientName = "",
                phoneNumber = "",
                details = ""
            )
        }

        val working = withContext(Dispatchers.Default) { prepareOcrBitmap(bitmap) }
        try {
            val (pass1Barcodes, pass1Text) = runSingleOcrPass(working)
            var bestBarcode = pickBestShippingBarcode(pass1Barcodes)
            var bestResult = mergeOcrPassResult(pass1Barcodes, pass1Text)
            var bestScore = scoreOfflineResult(bestResult, bestBarcode.isNotBlank())

            fun adoptCandidate(candidateBarcodes: List<Barcode>, candidateText: String) {
                val candBarcode = pickBestShippingBarcode(candidateBarcodes)
                val candResult = mergeOcrPassResult(candidateBarcodes, candidateText)
                if (bestBarcode.isBlank() && candBarcode.isNotBlank()) {
                    bestBarcode = candBarcode
                    bestResult = bestResult.copy(code39 = candBarcode, ambiguousChars = emptyList())
                }
                val candScore = scoreOfflineResult(candResult, candBarcode.isNotBlank())
                if (candScore > bestScore) {
                    bestScore = candScore
                    bestResult = if (candBarcode.isBlank() && bestBarcode.isNotBlank()) {
                        candResult.copy(code39 = bestBarcode, ambiguousChars = emptyList())
                    } else {
                        candResult
                    }
                }
            }

            // Escalation 1: Contrast-stretched grayscale pass for faded thermal labels, glare, or faint barcodes
            if (bestBarcode.isBlank() || !hasCompleteStreetAndCap(bestResult.address)) {
                val enhanced = withContext(Dispatchers.Default) { enhanceBitmapForOcr(working) }
                try {
                    val (enhBarcodes, enhText) = runSingleOcrPass(enhanced)
                    adoptCandidate(enhBarcodes, enhText)
                } finally {
                    if (enhanced !== working && !enhanced.isRecycled) enhanced.recycle()
                }
            }

            // Escalation 2: Orientation rescue (90° / 270° / 180°) when parcel was photographed sideways or upside down
            if (bestBarcode.isBlank() || !hasCompleteStreetAndCap(bestResult.address)) {
                for (angle in floatArrayOf(90f, 270f, 180f)) {
                    if (bestBarcode.isNotBlank() && hasCompleteStreetAndCap(bestResult.address)) break
                    val rotated = withContext(Dispatchers.Default) { rotateBitmapForOcr(working, angle) }
                    try {
                        val (rotBarcodes, rotText) = runSingleOcrPass(rotated)
                        adoptCandidate(rotBarcodes, rotText)
                    } finally {
                        if (rotated !== working && !rotated.isRecycled) rotated.recycle()
                    }
                }
            }

            bestResult
        } finally {
            if (working !== bitmap && !working.isRecycled) {
                working.recycle()
            }
        }
    }

    private fun pickBestShippingBarcode(barcodes: List<Barcode>): String {
        if (barcodes.isEmpty()) return ""
        val scored = barcodes.mapNotNull { barcode ->
            val raw = sanitizeLiveText(barcode.rawValue ?: barcode.displayValue.orEmpty())
            if (raw.isBlank()) return@mapNotNull null
            if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
                return@mapNotNull null
            }
            val clean = Code39Encoder.sanitizeCode39(raw).take(20)
            if (clean.length < 6) return@mapNotNull null
            val formatScore = when (barcode.format) {
                Barcode.FORMAT_CODE_39 -> 200
                Barcode.FORMAT_CODE_128, Barcode.FORMAT_ITF, Barcode.FORMAT_CODABAR -> 140
                Barcode.FORMAT_DATA_MATRIX, Barcode.FORMAT_QR_CODE -> 110
                else -> 60
            }
            val lengthScore = if (clean.length in 10..16) 40 else 0
            val digitScore = clean.count { it.isDigit() } * 2
            clean to (formatScore + lengthScore + digitScore)
        }
        return scored.maxByOrNull { it.second }?.first.orEmpty()
    }

    fun extractLiveOverlayHighlights(
        barcodes: List<Barcode>,
        textResult: Text?
    ): List<LiveCameraHighlight> {
        val barcodeBoxes = barcodes.mapNotNull { barcode ->
            val box = barcode.boundingBox ?: return@mapNotNull null
            if (box.left == box.right && box.top == box.bottom) return@mapNotNull null
            val raw = sanitizeLiveText(barcode.rawValue ?: barcode.displayValue.orEmpty())
            if (raw.length < 4) return@mapNotNull null
            if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
                return@mapNotNull null
            }
            LiveBarcodeBox(
                rawValue = raw,
                format = barcode.format,
                left = box.left.toFloat(),
                top = box.top.toFloat(),
                right = box.right.toFloat(),
                bottom = box.bottom.toFloat(),
                corners = barcode.cornerPoints?.map { it.x.toFloat() to it.y.toFloat() }.orEmpty()
            )
        }
        val ocrBlocks = textResult?.textBlocks?.map { block ->
            block.lines.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                if (box.left == box.right && box.top == box.bottom) return@mapNotNull null
                val txt = sanitizeLiveText(line.text)
                if (txt.isBlank()) return@mapNotNull null
                LiveOcrLineBox(
                    text = txt,
                    left = box.left.toFloat(),
                    top = box.top.toFloat(),
                    right = box.right.toFloat(),
                    bottom = box.bottom.toFloat(),
                    corners = line.cornerPoints?.map { it.x.toFloat() to it.y.toFloat() }.orEmpty()
                )
            }
        }.orEmpty()
        return classifyLiveHighlights(barcodeBoxes, ocrBlocks)
    }

    fun classifyLiveHighlights(
        barcodes: List<LiveBarcodeBox>,
        ocrBlocks: List<List<LiveOcrLineBox>>
    ): List<LiveCameraHighlight> {
        val results = mutableListOf<LiveCameraHighlight>()

        val barcodeHighlights = barcodes.mapNotNull { b ->
            if (!b.left.isFinite() || !b.top.isFinite() || !b.right.isFinite() || !b.bottom.isFinite()) {
                return@mapNotNull null
            }
            val safeRaw = sanitizeLiveText(b.rawValue)
            if (safeRaw.isBlank()) return@mapNotNull null
            val clean = sanitizeLiveText(
                Code39Encoder.sanitizeCode39(safeRaw).ifBlank { safeRaw }
            ).take(20)
            if (clean.isBlank()) return@mapNotNull null
            val prefix = if (b.format == Barcode.FORMAT_CODE_39) "CODE39" else "CODICE"
            val safeCorners = b.corners.filter { it.first.isFinite() && it.second.isFinite() }
            LiveCameraHighlight(
                left = minOf(b.left, b.right),
                top = minOf(b.top, b.bottom),
                right = maxOf(b.left, b.right),
                bottom = maxOf(b.top, b.bottom),
                corners = if (safeCorners.size == 4) safeCorners else emptyList(),
                label = "$prefix • $clean",
                value = clean,
                kind = LiveDetectionKind.BARCODE
            )
        }
        results.addAll(barcodeHighlights)

        for (blockLines in ocrBlocks) {
            if (blockLines.isEmpty()) continue
            val hasExplicitRecipient = blockLines.any { LIVE_RECIPIENT_HDR_RX.containsMatchIn(it.text) }
            val isSenderBlock = !hasExplicitRecipient && blockLines.any {
                LIVE_SENDER_HDR_RX.containsMatchIn(it.text) || LIVE_SENDER_CORP_RX.containsMatchIn(it.text)
            }

            for (lineBox in blockLines) {
                if (!lineBox.left.isFinite() || !lineBox.top.isFinite() ||
                    !lineBox.right.isFinite() || !lineBox.bottom.isFinite()
                ) {
                    continue
                }
                val raw = sanitizeLiveText(lineBox.text)
                if (raw.length < 4) continue
                val boxL = minOf(lineBox.left, lineBox.right)
                val boxT = minOf(lineBox.top, lineBox.bottom)
                val boxR = maxOf(lineBox.left, lineBox.right)
                val boxB = maxOf(lineBox.top, lineBox.bottom)
                val safeCorners = lineBox.corners
                    .filter { it.first.isFinite() && it.second.isFinite() }
                    .let { if (it.size == 4) it else emptyList() }
                val upper = raw.uppercase(Locale.ITALIAN)

                val trackingToken = LIVE_TRACKING_TOKEN_RX.findAll(upper)
                    .map { it.value }
                    .firstOrNull { tok ->
                        tok.count { it.isDigit() } >= 3 &&
                            !LIVE_PHONE_RX.containsMatchIn(tok) &&
                            !isLogisticsPackageNoise(tok)
                    }

                if (trackingToken != null) {
                    val overlapsBarcode = barcodeHighlights.any { b ->
                        rectOverlapRatio(boxL, boxT, boxR, boxB, b.left, b.top, b.right, b.bottom) >= 0.30f ||
                            b.value.equals(trackingToken, ignoreCase = true)
                    }
                    if (!overlapsBarcode) {
                        results += LiveCameraHighlight(
                            left = boxL,
                            top = boxT,
                            right = boxR,
                            bottom = boxB,
                            corners = safeCorners,
                            label = "CODICE • $trackingToken",
                            value = trackingToken,
                            kind = LiveDetectionKind.CODE39_TEXT
                        )
                    }
                    continue
                }

                if (!isSenderBlock) {
                    val isAddr = (LIVE_STREET_RX.containsMatchIn(raw) || LIVE_CAP_RX.containsMatchIn(raw)) &&
                        !isLogisticsPackageNoise(raw) &&
                        !LIVE_SENDER_CORP_RX.containsMatchIn(raw)
                    if (isAddr) {
                        val preview = sanitizeLiveText(
                            stripTrailingAddressClutter(raw, LIVE_PHONE_RX)
                                .replace(LIVE_DEST_PREFIX_RX, "")
                        ).take(28)
                        if (preview.isNotBlank()) {
                            results += LiveCameraHighlight(
                                left = boxL,
                                top = boxT,
                                right = boxR,
                                bottom = boxB,
                                corners = safeCorners,
                                label = "DEST • $preview",
                                value = preview,
                                kind = LiveDetectionKind.RECIPIENT_ADDR
                            )
                        }
                    }
                }
            }
        }

        return results
            .sortedBy {
                when (it.kind) {
                    LiveDetectionKind.BARCODE -> 0
                    LiveDetectionKind.CODE39_TEXT -> 1
                    LiveDetectionKind.RECIPIENT_ADDR -> 2
                }
            }
            .take(8)
    }

    private fun rectOverlapRatio(
        l1: Float, t1: Float, r1: Float, b1: Float,
        l2: Float, t2: Float, r2: Float, b2: Float
    ): Float {
        val xOverlap = (minOf(r1, r2) - maxOf(l1, l2)).coerceAtLeast(0f)
        val yOverlap = (minOf(b1, b2) - maxOf(t1, t2)).coerceAtLeast(0f)
        val interArea = xOverlap * yOverlap
        if (interArea <= 0f) return 0f
        val area1 = ((r1 - l1) * (b1 - t1)).coerceAtLeast(1f)
        val area2 = ((r2 - l2) * (b2 - t2)).coerceAtLeast(1f)
        return interArea / minOf(area1, area2)
    }

    private enum class LabelSectionRole { UNKNOWN, SENDER, RECIPIENT }

    private data class LabelSection(
        val role: LabelSectionRole,
        val lines: MutableList<String> = mutableListOf(),
        var hasStreet: Boolean = false,
        var hasCap: Boolean = false
    )

    fun parseTextOffline(rawText: String): LabelScanResult {
        val normalizedRawText = normalizeOcrTextForItalianLabel(rawText)
        val upperAll = normalizedRawText.uppercase(Locale.ITALIAN)

        val isRaccomandata = listOf(
            "RACCOMANDATA", "RACC.", "A.R.", "A/R", "ATTI GIUDIZIARI",
            "AVVISO DI RICEVIMENTO", "POSTA1", "POSTA4", "AG "
        ).any { it in upperAll }
        val parcelType = if (isRaccomandata) "RACCOMANDATA" else "PACCO"

        val bestTrackingCode = extractBestTrackingCode(normalizedRawText)

        val ambiguousList = mutableListOf<AmbiguousChar>()
        bestTrackingCode.forEachIndexed { idx, ch ->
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

        val phoneRegex = Regex("(?<!\\d)(?:\\+39|0039)?\\s*(?:3\\d{2}|0\\d{1,3})[\\s\\-\\.]?\\d{3,4}[\\s\\-\\.]?\\d{3,4}(?!\\d)")
        val mobilePhoneRegex = Regex("(?<!\\d)(?:\\+39|0039)?\\s*3\\d{2}[\\s\\-\\.]?\\d{3,4}[\\s\\-\\.]?\\d{3,4}(?!\\d)")
        val streetRegex = Regex(
            "(?i)(?:\\b(?:via|viale|v1a|v14|vla|v!a|v1ale|via1e|piazza|p1azza|piazzetta|piazzale|corso|c0rso|strada|vicolo|vico|largo|lungomare|lungotevere|lungarno|circonvallazione|salita|discesa|traversa|localita|località|frazione|borgata|borgo|contrada|regione|rione|rotonda|galleria|corte|cascina|parco|residence|calle|fondamenta|zona\\s+ind(?:ustriale)?)|(?:^|\\s)(?:(?:v\\.le|v\\.lo|vle|vlo|p\\.zza|p\\.za|p\\.tta|p\\.le|pza|pzza|ple|c\\.so|c/so|cso|l\\.go|lgo|str\\.|vic\\.|trav\\.|loc\\.|fraz\\.|c\\.da|cda|reg\\.|borg\\.|casc\\.)(?:\\s|\\b|$)|(?:s\\.s\\.|s\\.p\\.|s\\.r\\.|ss\\s?\\d+|sp\\s?\\d+|sr\\s?\\d+)(?=\\s|\\d|$))|(?:^|[:\\-,]\\s*)v[./]\\s*[A-Za-zÀ-ÿ]).*"
        )
        val capRegex = Regex(
            "(?:IT-)?\\b\\d{5}(?:\\s*[-,]\\s*|\\s+)(?!(?:KG|GR|GRAMMI|CM|MM|PZ|PEZZI|COLL[OI]|ORDINE|ORDER|RIF|LDV|AWB|EUR|EURO)\\b)[A-Za-zÀ-ÿ'\\s()/-]{2,}"
        )
        val standaloneCivicRegex = Regex(
            "(?i)^\\s*(?:(?:n[°.]?|nr\\.?|num\\.?)\\s*)?(?:\\d{1,4}(?:\\s*[/-]?\\s*[A-Za-z]{1,2})?(?:\\s*(?:rosso|nero))?|s\\.?n\\.?c\\.?)\\s*$"
        )
        val standaloneCapLineRegex = Regex("^\\s*(?:IT-)?\\d{5}\\s*$")
        val countryOnlyLineRegex = Regex("(?i)^\\s*(?:ITALIA|ITALY|IT|REPUBBLICA\\s+ITALIANA)\\s*$")
        val detailKeywords = listOf(
            "CITOFONO", "CAMPANELLO", "PIANO", "SCALA", "INTERNO", "INT.",
            "CANCELLO", "PORTINERIA", "CUSTODE", "CONTRASSEGNO", "COD ", "INDICAZIONI",
            "NOTE", "LASCIARE", "CONSEGNARE", "CHIAMARE", "SUONARE",
            "PALAZZINA", "CORTILE", "PRESSO", "C/O", "ORARIO", "LOCKER", "FERMOPOSTA", "PUNTO POSTE"
        )
        val nonNameStartRegex = Regex(
            "^\\s*(?:TEL|CELL|FAX|MAIL|E-?MAIL|P\\.?\\s*IVA|C\\.?\\s*F|COD\\.?\\s*FISC|ORDINE|ORDER|FATTURA|INVOICE|DDT|LDV|AWB|RIF|SKU|LOTTO|TRACKING|SPEDIZIONE|PESO|WEIGHT|DIMENSIONI|DATA|CORRIERE|COLLO|COLLI|CITOFONO|CAMPANELLO|PIANO|SCALA|INTERNO|INT|CANCELLO|PORTINERIA|CUSTODE|CONTRASSEGNO|NOTE|INDICAZIONI|ORARIO|CONSEGNARE|LASCIARE|SUONARE|CHIAMARE|POSTE\\s+ITALIANE|SDA\\s+EXPRESS|BRT\\s+CORRIERE|GLS\\s+ITALY|DHL\\s+EXPRESS|UPS|FEDEX|TNT|INPOST|CRONO|SERVIZIO\\s+CLIENTI|ASSISTENZA|EXPRESS|PRIORITY|STANDARD|NEXT\\s+DAY|FRAGILE|PAGAMENTO|IMPORTO|TOTALE|SPETT\\.?L?E?|ATT\\.?NE)\\b",
            RegexOption.IGNORE_CASE
        )

        val inlineHeaderSplitRegex = Regex(
            "(?:\\s*\\|\\s*|\\s+)(?=(?:(?:DATI\\s+MITTENTE|RIF\\.?\\s*MITTENTE|MITTENTE|MITT\\.?|SPEDITORE|SPEDITO\\s+DA|INVIATO\\s+DA|RETURN\\s+TO|RESO\\s+A|IN\\s+CASO\\s+DI\\s+MANCATA\\s+CONSEGNA|INDIRIZZO\\s+DI\\s+CONSEGNA|INDIRIZZO\\s+DI\\s+SPEDIZIONE|PRESSO\\s+DESTINATARIO|CONSEGNA\\s+PRESSO|DESTINATARIO|DESTINAZIONE|DEST\\.?\\s*MERCE|DEST\\.?|CONSEGNARE\\s+A|CONSEGNA\\s+A|SPEDIRE\\s+A|SHIP\\s+TO|DELIVER\\s+TO|RECIPIENT)(?:\\s*[:\\-]|\\s+))|(?:(?:FROM|DA|TO|A)\\s*[:\\-]))",
            RegexOption.IGNORE_CASE
        )
        val senderHeaderRegex = Regex(
            "^\\s*(?:(?:DATI\\s+MITTENTE|RIF\\.?\\s*MITTENTE|MITTENTE|MITT\\.?|SPEDITORE|SPEDITO\\s+DA|INVIATO\\s+DA|ORDINE\\s+DA|RETURN\\s+TO|RESO\\s+A|RESTITUIRE\\s+A|IN\\s+CASO\\s+DI\\s+MANCATA\\s+CONSEGNA|SE\\s+NON\\s+RECAPITATO|SENDER|SHIPPER|PARTENZA)(?:\\s*[:\\-]|\\s+|$)|(?:FROM|DA|RESO)(?:\\s*[:\\-]|\\s*$))",
            RegexOption.IGNORE_CASE
        )
        val recipientHeaderRegex = Regex(
            "^\\s*(?:(?:INDIRIZZO\\s+DI\\s+CONSEGNA|INDIRIZZO\\s+DI\\s+SPEDIZIONE|PRESSO\\s+DESTINATARIO|CONSEGNA\\s+PRESSO|DESTINATARIO|DESTINAZIONE|DEST\\.?\\s*MERCE|DEST\\.?|CONSEGNARE\\s+A|CONSEGNA\\s+A|SPEDIRE\\s+A|SHIP\\s+TO|DELIVER\\s+TO|RECIPIENT|SPETT\\.?LE)(?:\\s*[:\\-]|\\s+|$)|(?:CONSEGNA|DEST|A|TO|C\\.A\\.|ATT\\.?NE)(?:\\s*[:\\-]|\\s*$))",
            RegexOption.IGNORE_CASE
        )
        val senderCorporateHintRegex = Regex(
            "(?i)\\b(s\\.r\\.l\\.?|srl|s\\.p\\.a\\.?|spa|s\\.a\\.s\\.?|snc|logistic|logistica|magazzino|filiale|deposito|piattaforma|smistamento|warehouse|fulfillment|amazon|zalando|vinted|ebay|temu|shein|p\\.?\\s*iva|servizio\\s+clienti|assistenza|sede\\s+legale|res[oi]|return|hub)\\b"
        )

        fun isImplicitStreetLine(line: String, lineIndex: Int = -1, linesList: List<String> = emptyList()): Boolean {
            val cleaned = stripTrailingAddressClutter(line, phoneRegex)
            if (cleaned.length < 4) return false
            if (capRegex.containsMatchIn(cleaned) || phoneRegex.containsMatchIn(cleaned)) return false
            if (nonNameStartRegex.containsMatchIn(cleaned) || senderCorporateHintRegex.containsMatchIn(cleaned)) return false
            if (isLogisticsPackageNoise(cleaned)) return false
            if (detailKeywords.any { k ->
                    k in listOf("CONTRASSEGNO", "CITOFONO", "CAMPANELLO", "PRESSO", "C/O", "ORARIO", "LOCKER", "FERMOPOSTA") &&
                        cleaned.contains(k, ignoreCase = true)
                }
            ) return false
            val withoutSubUnit = cleaned
                .replace(Regex("(?i)(?:,|\\s)+(?:scala|sc\\.|piano|p\\.|interno|int\\.|palazzina|pal\\.)\\s*[A-Za-z0-9]{1,4}.*$"), "")
                .trim()
            val hasWords = Regex("[A-Za-zÀ-ÿ]{2,}").containsMatchIn(withoutSubUnit)
            if (!hasWords) return false
            val hasHouseNum = Regex(
                "(?:,|\\s)(?:(?:n[°.]?|nr\\.?)\\s*)?(?:\\d{1,4}(?:\\s*[/-]?\\s*[A-Za-z]{1,2})?|s\\.?n\\.?c\\.?)\\s*$",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(withoutSubUnit)
            if (hasHouseNum) return true
            if (lineIndex >= 0 && (lineIndex + 1) < linesList.size) {
                val nextLine = linesList[lineIndex + 1].trim()
                if (standaloneCivicRegex.matches(nextLine) && cleaned.count { it.isDigit() } == 0) {
                    return true
                }
            }
            return false
        }

        val preprocessedLines = normalizedRawText
            .replace(inlineHeaderSplitRegex, "\n")
            .lines()
            .map { it.trim() }

        val sections = mutableListOf<LabelSection>()
        var currentSection = LabelSection(LabelSectionRole.UNKNOWN)
        var previousWasBlank = false
        var senderSawLogisticsBarrier = false

        fun commitCurrentAndStart(role: LabelSectionRole) {
            if (currentSection.lines.isNotEmpty() || currentSection.role != LabelSectionRole.UNKNOWN) {
                sections.add(currentSection)
            }
            currentSection = LabelSection(role)
            senderSawLogisticsBarrier = false
        }

        fun appendToCurrent(line: String, lineIndex: Int) {
            currentSection.lines.add(line)
            if (streetRegex.containsMatchIn(line) || isImplicitStreetLine(line, lineIndex, preprocessedLines)) {
                currentSection.hasStreet = true
            }
            if (capRegex.containsMatchIn(line)) currentSection.hasCap = true
        }

        fun lookaheadHasAddressBeforeNextHeader(fromIndex: Int): Pair<Boolean, Boolean> {
            for (j in fromIndex until preprocessedLines.size) {
                val next = preprocessedLines[j]
                if (next.isEmpty()) continue
                if (senderHeaderRegex.containsMatchIn(next) || recipientHeaderRegex.containsMatchIn(next)) {
                    break
                }
                if (streetRegex.containsMatchIn(next) || isImplicitStreetLine(next, j, preprocessedLines)) return true to true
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
                if (remainder.isNotBlank()) appendToCurrent(remainder, i)
                previousWasBlank = false
                continue
            }

            val recipientMatch = recipientHeaderRegex.find(line)
            if (recipientMatch != null) {
                commitCurrentAndStart(LabelSectionRole.RECIPIENT)
                val remainder = line.removeRange(recipientMatch.range).trim().trimStart(':', '-', ' ').trim()
                if (remainder.isNotBlank()) appendToCurrent(remainder, i)
                previousWasBlank = false
                continue
            }

            val isStreet = streetRegex.containsMatchIn(line) || isImplicitStreetLine(line, i, preprocessedLines)
            val isCap = capRegex.containsMatchIn(line)
            val isPhone = phoneRegex.containsMatchIn(line) && line.count { it.isDigit() } >= 6
            val isDetail = detailKeywords.any { line.contains(it, ignoreCase = true) } &&
                !senderCorporateHintRegex.containsMatchIn(line)
            val isBarcodeOrTrackingLine = bestTrackingCode.isNotBlank() &&
                (line.equals(bestTrackingCode, ignoreCase = true) ||
                    line.replace("*", "").replace(" ", "").equals(bestTrackingCode, ignoreCase = true))
            val isNoise = isBarcodeOrTrackingLine ||
                isLogisticsPackageNoise(line) ||
                countryOnlyLineRegex.matches(line) ||
                (!isCap && !standaloneCapLineRegex.matches(line) && line.count { it.isLetter() } < 3 && !standaloneCivicRegex.matches(line))

            if (currentSection.role == LabelSectionRole.SENDER &&
                currentSection.lines.isNotEmpty() &&
                (isBarcodeOrTrackingLine || isLogisticsPackageNoise(line))
            ) {
                senderSawLogisticsBarrier = true
            }

            val shouldStartNewBlock = when {
                // Keep CAP -> Street pairs together inside the same block (even if separated by blank block spacing)
                currentSection.hasCap && !currentSection.hasStreet && isStreet &&
                    currentSection.role != LabelSectionRole.SENDER -> false
                currentSection.hasCap && (isStreet || isCap) -> true
                currentSection.hasCap && !isPhone && !isDetail && !isNoise -> {
                    val (_, hasAnyAddrAhead) = lookaheadHasAddressBeforeNextHeader(i + 1)
                    previousWasBlank || hasAnyAddrAhead
                }
                currentSection.hasStreet && !currentSection.hasCap && isStreet -> true
                currentSection.hasStreet && !currentSection.hasCap && previousWasBlank &&
                    !isCap && !isPhone && !isDetail && !isNoise && !standaloneCivicRegex.matches(line) -> {
                    val (hasStreetBeforeCap, _) = lookaheadHasAddressBeforeNextHeader(i + 1)
                    hasStreetBeforeCap
                }
                currentSection.role == LabelSectionRole.SENDER &&
                    senderSawLogisticsBarrier &&
                    !isPhone && !isDetail && !isNoise &&
                    (isStreet || isCap || lookaheadHasAddressBeforeNextHeader(i + 1).let { it.first && it.second }) -> true
                currentSection.role == LabelSectionRole.SENDER &&
                    !currentSection.hasStreet && !currentSection.hasCap &&
                    previousWasBlank &&
                    currentSection.lines.any { senderCorporateHintRegex.containsMatchIn(it) } &&
                    !senderCorporateHintRegex.containsMatchIn(line) &&
                    !isPhone && !isDetail && !isNoise &&
                    lookaheadHasAddressBeforeNextHeader(i).let { it.first && it.second } -> true
                else -> false
            }

            if (shouldStartNewBlock) {
                commitCurrentAndStart(LabelSectionRole.UNKNOWN)
            }
            appendToCurrent(line, i)
            previousWasBlank = false
        }
        if (currentSection.lines.isNotEmpty()) {
            sections.add(currentSection)
        }

        val initialNonSender = sections.filter { it.role != LabelSectionRole.SENDER && it.lines.isNotEmpty() }
        // Rescue case: MITTENTE: line without street/CAP followed immediately (no blank line) by corporate hint -> personal recipient -> street -> CAP
        val rescuedSections = if (initialNonSender.none { it.hasStreet || it.hasCap } &&
            sections.any { it.role == LabelSectionRole.SENDER && (it.hasStreet || it.hasCap) }
        ) {
            val out = sections.toMutableList()
            val senderIdx = sections.indexOfFirst { it.role == LabelSectionRole.SENDER && (it.hasStreet || it.hasCap) }
            if (senderIdx >= 0) {
                val sLines = sections[senderIdx].lines
                val firstCorpIdx = sLines.indexOfFirst { senderCorporateHintRegex.containsMatchIn(it) }
                val firstStreetIdx = sLines.indexOfFirst { streetRegex.containsMatchIn(it) || isImplicitStreetLine(it, -1, sLines) }
                if (firstCorpIdx >= 0 && firstStreetIdx > firstCorpIdx) {
                    val splitStart = ((firstCorpIdx + 1) until firstStreetIdx).firstOrNull { idx ->
                        val cand = sLines[idx]
                        !senderCorporateHintRegex.containsMatchIn(cand) &&
                            !nonNameStartRegex.containsMatchIn(cand) &&
                            !isLogisticsPackageNoise(cand) &&
                            !phoneRegex.containsMatchIn(cand) &&
                            cand.count { it.isLetter() } >= 4
                    } ?: firstStreetIdx
                    val tailLines = sLines.subList(splitStart, sLines.size).toMutableList()
                    val rescued = LabelSection(
                        role = LabelSectionRole.UNKNOWN,
                        lines = tailLines,
                        hasStreet = tailLines.any { streetRegex.containsMatchIn(it) || isImplicitStreetLine(it, -1, tailLines) },
                        hasCap = tailLines.any { capRegex.containsMatchIn(it) }
                    )
                    if (rescued.hasStreet || rescued.hasCap) {
                        out[senderIdx] = sections[senderIdx].copy(lines = sLines.subList(0, splitStart).toMutableList())
                        out.add(senderIdx + 1, rescued)
                    }
                }
            }
            out
        } else {
            sections
        }

        val nonSenderSections = rescuedSections.filter { it.role != LabelSectionRole.SENDER && it.lines.isNotEmpty() }
        val chosenSection: LabelSection? = if (nonSenderSections.isEmpty()) {
            null
        } else {
            val explicitRecipients = nonSenderSections.filter { it.role == LabelSectionRole.RECIPIENT }
            if (explicitRecipients.isNotEmpty()) {
                explicitRecipients.maxByOrNull { s ->
                    (if (s.hasStreet) 4 else 0) + (if (s.hasCap) 4 else 0) + s.lines.size
                }
            } else {
                val addressCandidates = nonSenderSections.filter { s ->
                    (s.hasStreet || s.hasCap) &&
                        !s.lines.all { isLogisticsPackageNoise(it) || senderCorporateHintRegex.containsMatchIn(it) }
                }
                when {
                    addressCandidates.isEmpty() -> {
                        nonSenderSections.lastOrNull { it.hasStreet || it.hasCap }
                    }
                    addressCandidates.size == 1 -> {
                        val sole = addressCandidates.first()
                        val hasStrongCorporateSenderOnly = sole.lines.any {
                            Regex("(?i)\\b(res[oi]|return|servizio\\s+clienti|sede\\s+legale|filiale\\s+di\\s+partenza|centro\\s+logistico|smistamento)\\b")
                                .containsMatchIn(it)
                        }
                        if (hasStrongCorporateSenderOnly && !sole.lines.any { mobilePhoneRegex.containsMatchIn(it) }) {
                            null
                        } else {
                            sole
                        }
                    }
                    else -> addressCandidates.withIndex().maxByOrNull { (idx, s) ->
                        var score = 0
                        if (s.hasStreet && s.hasCap) score += 20 else score += 10
                        if (s.lines.any { l ->
                                detailKeywords.any { l.contains(it, ignoreCase = true) } &&
                                    !senderCorporateHintRegex.containsMatchIn(l)
                            }
                        ) score += 8
                        if (s.lines.any { mobilePhoneRegex.containsMatchIn(it) }) score += 6
                        val hasPersonalName = s.lines.any { l ->
                            !streetRegex.containsMatchIn(l) &&
                                !isImplicitStreetLine(l) &&
                                !capRegex.containsMatchIn(l) &&
                                !phoneRegex.containsMatchIn(l) &&
                                !nonNameStartRegex.containsMatchIn(l) &&
                                !senderCorporateHintRegex.containsMatchIn(l) &&
                                !isLogisticsPackageNoise(l) &&
                                l.count { it.isLetter() } >= 4 &&
                                l.count { it.isDigit() } <= 2
                        }
                        if (hasPersonalName) score += 5
                        if (s.lines.any { senderCorporateHintRegex.containsMatchIn(it) }) score -= 18
                        score += idx * 6
                        score
                    }?.value
                }
            }
        }

        val targetLines = chosenSection?.lines.orEmpty()
        val targetText = targetLines.joinToString("\n")

        val detectedPhone = phoneRegex.findAll(targetText)
            .map { it.value.replace(Regex("\\s+"), " ").trim() }
            .firstOrNull { !isTollFreeOrServiceNumber(it) }
            ?: ""

        val addressLines = mutableListOf<String>()
        var inlineNameCandidate = ""
        var pickedStreetLine = ""
        var pickedCapLine = ""

        fun cleanStreetCandidate(rawStreetLine: String, lineIndex: Int): String {
            var cleanStreetPart = stripTrailingAddressClutter(rawStreetLine, phoneRegex)
                .replace(Regex("(?i)\\b(?:V1a|V14|Vla|V!a)\\b"), "Via")
                .replace(Regex("(?i)\\b(?:V1ale|Via1e)\\b"), "Viale")
                .replace(Regex("(?i)\\bP1azza\\b"), "Piazza")
                .replace(Regex("(?i)\\bC0rso\\b"), "Corso")
            if (cleanStreetPart.isBlank() || isLogisticsPackageNoise(cleanStreetPart)) return ""
            val hasCivicInside = Regex("(?:^|\\s|,)(?:\\d{1,4}(?:\\s*[/-]?\\s*[A-Za-z]{1,2})?|s\\.?n\\.?c\\.?)\\s*$", RegexOption.IGNORE_CASE)
                .containsMatchIn(cleanStreetPart)
            if (!hasCivicInside && (lineIndex + 1) < targetLines.size) {
                val nextLine = targetLines[lineIndex + 1].trim()
                if (standaloneCivicRegex.matches(nextLine)) {
                    val cleanCivic = nextLine
                        .replace(Regex("(?i)^(?:n[°.]?|nr\\.?|num\\.?)\\s*"), "")
                        .trim()
                    if (cleanCivic.isNotBlank()) {
                        cleanStreetPart = "$cleanStreetPart $cleanCivic"
                    }
                }
            }
            return cleanStreetPart
        }

        targetLines.forEachIndexed { i, line ->
            val streetMatch = streetRegex.find(line)
            if (streetMatch != null && pickedStreetLine.isBlank()) {
                val prefix = line.substring(0, streetMatch.range.first).trim()
                val cleanPrefix = prefix.trimEnd('-', ':', ',', ' ').trim()
                if (cleanPrefix.isNotBlank() &&
                    inlineNameCandidate.isBlank() &&
                    !nonNameStartRegex.containsMatchIn(cleanPrefix) &&
                    !senderCorporateHintRegex.containsMatchIn(cleanPrefix) &&
                    !isLogisticsPackageNoise(cleanPrefix) &&
                    cleanPrefix.count { it.isLetter() } >= 4 &&
                    cleanPrefix.count { it.isDigit() } <= 2
                ) {
                    inlineNameCandidate = cleanPrefix
                }
                val candidateStreet = cleanStreetCandidate(line.substring(streetMatch.range.first), i)
                if (candidateStreet.isNotBlank()) {
                    pickedStreetLine = candidateStreet
                }

                if (!capRegex.containsMatchIn(pickedStreetLine)) {
                    for (j in (i + 1) until targetLines.size) {
                        val ahead = targetLines[j]
                        if (streetRegex.containsMatchIn(ahead)) break
                        if (capRegex.containsMatchIn(ahead) && !isLogisticsPackageNoise(ahead)) {
                            val cleanCapPart = stripTrailingAddressClutter(ahead, phoneRegex)
                            if (cleanCapPart.isNotBlank() && pickedCapLine.isBlank()) {
                                pickedCapLine = cleanCapPart
                            }
                            break
                        }
                    }
                }
            } else if (pickedStreetLine.isBlank() && isImplicitStreetLine(line, i, targetLines)) {
                val candidateStreet = cleanStreetCandidate(line, i)
                if (candidateStreet.isNotBlank()) {
                    pickedStreetLine = candidateStreet
                }
            }

            if (pickedCapLine.isBlank() &&
                !capRegex.containsMatchIn(pickedStreetLine) &&
                capRegex.containsMatchIn(line) &&
                !isLogisticsPackageNoise(line)
            ) {
                val cleanCap = stripTrailingAddressClutter(line, phoneRegex)
                if (cleanCap.isNotBlank()) pickedCapLine = cleanCap
            }
        }
        if (pickedStreetLine.isNotBlank()) addressLines.add(pickedStreetLine)
        if (pickedCapLine.isNotBlank()) addressLines.add(pickedCapLine)
        val detectedAddress = addressLines.distinct().joinToString(", ").trim()

        val pureRecipientLine = targetLines.firstOrNull { line ->
            !streetRegex.containsMatchIn(line) &&
                !isImplicitStreetLine(line) &&
                !standaloneCivicRegex.matches(line) &&
                !capRegex.containsMatchIn(line) &&
                !phoneRegex.containsMatchIn(line) &&
                !nonNameStartRegex.containsMatchIn(line) &&
                !senderCorporateHintRegex.containsMatchIn(line) &&
                !isLogisticsPackageNoise(line) &&
                !detailKeywords.any { k -> line.trimStart().startsWith(k, ignoreCase = true) } &&
                !(bestTrackingCode.isNotBlank() && line.equals(bestTrackingCode, ignoreCase = true)) &&
                !line.contains("RACCOMANDATA", ignoreCase = true) &&
                line.count { it.isLetter() } >= 4 &&
                line.count { it.isDigit() } <= 2
        }?.trim()

        val rescuedNameBeforePhone = if (pureRecipientLine.isNullOrBlank() && inlineNameCandidate.isBlank()) {
            targetLines.firstNotNullOfOrNull { line ->
                val phoneMatch = phoneRegex.find(line) ?: return@firstNotNullOfOrNull null
                val prefix = line.substring(0, phoneMatch.range.first)
                    .replace(Regex("(?i)\\s*[-•,|]?\\s*(?:TEL\\.?|CELL\\.?|TELEFONO|PHONE)\\s*[:\\-]?\\s*$"), "")
                    .trimEnd('-', ',', ':', ' ')
                    .trim()
                if (prefix.isNotBlank() &&
                    !streetRegex.containsMatchIn(prefix) &&
                    !capRegex.containsMatchIn(prefix) &&
                    !nonNameStartRegex.containsMatchIn(prefix) &&
                    !senderCorporateHintRegex.containsMatchIn(prefix) &&
                    !isLogisticsPackageNoise(prefix) &&
                    prefix.count { it.isLetter() } >= 4 &&
                    prefix.count { it.isDigit() } <= 2
                ) {
                    prefix
                } else null
            }.orEmpty()
        } else ""

        val recipient = pureRecipientLine?.takeIf { it.isNotBlank() }
            ?: inlineNameCandidate.ifBlank { rescuedNameBeforePhone }

        val rawDetails = targetLines.filter { l ->
            !senderCorporateHintRegex.containsMatchIn(l) &&
                detailKeywords.any { k -> l.contains(k, ignoreCase = true) } &&
                !(streetRegex.containsMatchIn(l) && !listOf("CITOFONO", "CAMPANELLO", "PIANO", "SCALA", "INTERNO", "INT.", "CANCELLO", "PORTINERIA", "CONTRASSEGNO").any { l.contains(it, ignoreCase = true) })
        }.joinToString(" • ")

        return postSanitizeScanResult(
            LabelScanResult(
                code39 = bestTrackingCode,
                ambiguousChars = ambiguousList.take(5),
                parcelType = parcelType,
                address = detectedAddress,
                recipientName = recipient,
                phoneNumber = detectedPhone,
                details = rawDetails,
                rawText = rawText,
                usedOnlineAi = false
            )
        )
    }

    internal fun postSanitizeScanResult(raw: LabelScanResult): LabelScanResult {
        val cleanPhone = sanitizePhoneNumber(raw.phoneNumber)
        val cleanRecipient = sanitizeRecipientName(raw.recipientName)
        val cleanAddress = sanitizeExtractedAddress(raw.address)
        val cleanDetails = sanitizeDeliveryDetails(raw.details)
        return raw.copy(
            code39 = raw.code39.uppercase(Locale.ROOT).trim(),
            parcelType = if (raw.parcelType == "RACCOMANDATA") "RACCOMANDATA" else "PACCO",
            address = cleanAddress,
            recipientName = cleanRecipient,
            phoneNumber = cleanPhone,
            details = cleanDetails
        )
    }

    internal fun sanitizeExtractedAddress(raw: String): String {
        if (raw.isBlank()) return ""
        val senderRejectRegex = Regex(
            "(?i)^\\s*(?:MITTENTE|MITT\\.?|SPEDITORE|SPEDITO\\s+DA|INVIATO\\s+DA|RETURN\\s+TO|RESO\\s+A|RESTITUIRE\\s+A|FROM|DA|SEDE\\s+LEGALE|FILIALE|DEPOSITO|CENTRO\\s+LOGISTICO|SMISTAMENTO)\\b"
        )
        val stripPrefixRegex = Regex(
            "(?i)^\\s*(?:INDIRIZZO\\s+DI\\s+CONSEGNA|PRESSO\\s+DESTINATARIO|DESTINATARIO|DESTINAZIONE|DEST\\.?|CONSEGNARE\\s+A|CONSEGNA\\s+A|SPEDIRE\\s+A|SHIP\\s+TO|DELIVER\\s+TO|RECIPIENT|TO|A)\\s*[:\\-]+\\s*"
        )
        val phonePattern = Regex("(?<!\\d)(?:\\+39|0039)?\\s*(?:3\\d{2}|0\\d{1,3})[\\s\\-\\.]?\\d{3,4}[\\s\\-\\.]?\\d{3,4}(?!\\d)")

        val parts = raw.lines()
            .flatMap { it.split(';') }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .mapNotNull { segment ->
                if (senderRejectRegex.containsMatchIn(segment)) return@mapNotNull null
                val withoutPrefix = segment.replace(stripPrefixRegex, "").trim()
                val cleaned = stripTrailingAddressClutter(withoutPrefix, phonePattern)
                if (cleaned.isBlank() ||
                    senderRejectRegex.containsMatchIn(cleaned) ||
                    isLogisticsPackageNoise(cleaned)
                ) {
                    null
                } else {
                    cleaned
                }
            }
        return parts.distinct().joinToString(", ").trim()
    }

    internal fun sanitizeRecipientName(raw: String): String {
        if (raw.isBlank()) return ""
        val cleaned = raw
            .replace(Regex("(?i)^\\s*(?:DESTINATARIO|DEST\\.?|RECIPIENT|CONSEGNARE\\s+A|SPEDIRE\\s+A|SHIP\\s+TO|DELIVER\\s+TO|A|TO)\\s*[:\\-]+\\s*"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isBlank()) return ""
        if (Regex("(?i)^\\s*(?:MITTENTE|MITT\\.?|FROM|DA|SPEDITORE|RETURN|RESO|P\\.?\\s*IVA|C\\.?\\s*F|ORDINE|ORDER|FATTURA|DDT|LDV|AWB|TRACKING|PESO|WEIGHT|HUB|DEPOSITO|FILIALE)\\b").containsMatchIn(cleaned)) {
            return ""
        }
        if (cleaned.contains('@') || cleaned.contains("http", ignoreCase = true) || cleaned.contains("www.", ignoreCase = true)) {
            return ""
        }
        if (isLogisticsPackageNoise(cleaned)) return ""
        if (cleaned.count { it.isLetter() } < 3) return ""
        if (cleaned.count { it.isDigit() } > 4) return ""
        return cleaned
    }

    internal fun sanitizePhoneNumber(raw: String): String {
        if (raw.isBlank()) return ""
        if (Regex("(?i)\\b(?:MITTENTE|MITT\\.?|SERVIZIO\\s+CLIENTI|ASSISTENZA|NUMERO\\s+VERDE)\\b").containsMatchIn(raw)) {
            return ""
        }
        if (isTollFreeOrServiceNumber(raw)) return ""
        val phoneRegex = Regex("(?<!\\d)(?:\\+39|0039)?\\s*(?:3\\d{2}|0\\d{1,3})[\\s\\-\\.]?\\d{3,4}[\\s\\-\\.]?\\d{3,4}(?!\\d)")
        val match = phoneRegex.find(raw)?.value?.replace(Regex("\\s+"), " ")?.trim() ?: return ""
        return if (isTollFreeOrServiceNumber(match)) "" else match
    }

    private fun isTollFreeOrServiceNumber(phone: String): Boolean {
        val digits = phone.filter { it.isDigit() }
            .removePrefix("0039")
            .removePrefix("39")
        return digits.startsWith("800") ||
            digits.startsWith("803") ||
            digits.startsWith("848") ||
            digits.startsWith("199") ||
            digits.startsWith("892") ||
            digits.startsWith("899")
    }

    private fun stripTrailingAddressClutter(line: String, phoneRegex: Regex): String {
        return line
            .replace(Regex("(?i)\\s*[-•,|]?\\s*\\b(?:TEL\\.?|CELL\\.?|TELEFONO|PHONE)\\s*[:\\-]?\\s*" + phoneRegex.pattern + ".*$"), "")
            .replace(Regex("(?i)\\s*[-•,|]?\\s*\\b(?:P\\.?\\s*IVA|C\\.?\\s*F\\.?|COD\\.?\\s*FISC\\.?|ORDINE|ORDER|FATTURA|INVOICE|DDT|LDV|AWB|RIF\\.?|SKU|PESO|WEIGHT|COLL[OI]|BAY|BAIA|LINEA|HUB)\\s*[:\\-#]?\\s*[A-Z0-9._\\-/]+.*$"), "")
            .replace(Regex("(?i)\\s+[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}.*$"), "")
            .replace(Regex("(?i)\\s+(?:https?://|www\\.)\\S+.*$"), "")
            .trim()
            .trimEnd('-', ',', ';', ' ')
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

        if (upper.contains('@') && Regex("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}").containsMatchIn(upper)) return true
        if (upper.contains("HTTP://") || upper.contains("HTTPS://") || upper.contains("WWW.")) return true

        if (Regex("^\\d+(?:[.,]\\d+)?\\s*(?:G|GR|GRAMMI|KG|LB|OZ|CM|MM|M|VOL)$").matches(upper)) return true
        if (Regex("^\\d+(?:[.,]\\d+)?\\s*[X×]\\s*\\d+(?:[.,]\\d+)?(?:\\s*[X×]\\s*\\d+(?:[.,]\\d+)?)?(?:\\s*(?:CM|MM))?$").matches(upper)) return true
        if (Regex("^(?:PESO|WEIGHT|WT|DIM(?:ENSIONI)?|VOL(?:UME)?)[:\\s]*\\d+(?:[.,]\\d+)?(?:\\s*(?:G|GR|KG|LB|CM|MM))?.*$").matches(upper)) return true

        if (Regex("^(?:LUN|MAR|MER|GIO|VEN|SAB|DOM|MON|TUE|WED|THU|FRI|SAT|SUN)\\s+\\d{1,2}[-/][A-Z0-9]{2,4}(?:[-/]\\d{2,4})?$").matches(upper)) return true
        if (Regex("^\\d{1,2}[-/](?:GEN|FEB|MAR|APR|MAG|GIU|LUG|AGO|SET|OTT|NOV|DIC|JAN|MAY|JUN|JUL|AUG|SEP|OCT|DEC)(?:[-/]\\d{2,4})?$").matches(upper)) return true
        if (Regex("^(?:SPEDITO\\s+IL|DATA\\s+SPEDIZIONE|PRINT(?:ED)?\\s+ON|DATA)[:\\s]*\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4}.*$").matches(upper)) return true

        if (Regex("^(?:P\\.?\\s*IVA|PARTITA\\s+IVA|C\\.?\\s*F\\.?|COD\\.?\\s*FISC(?:ALE)?|REA|SDI|PEC)\\b.*$").matches(upper)) return true
        if (Regex("^(?:ORDINE|ORDER|FATTURA|INVOICE|DDT|LDV|AWB|SKU|LOTTO|TRACKING|RIF\\.?\\s*(?:ORDINE|CLIENTE|MITT)?|RIFERIMENTO)\\s*[:\\-#]?\\s*[A-Z0-9._\\-/]+.*$").matches(upper)) return true
        if (Regex("^(?:COLLO|COLLI|PZ|PEZZI)\\s*[:\\-#]?\\s*\\d+(?:\\s*/\\s*\\d+)?$").matches(upper)) return true
        if (Regex("^(?:PRESSO|C/O)\\s+(?:MAGAZZINO|HUB|DEPOSITO|FILIALE|PIATTAFORMA|SEDE).*$").matches(upper)) return true
        if (Regex("^(?:MITTENTE|MITT\\.?|FROM|SPEDITORE|RESO|RETURN|SERVIZIO\\s+CLIENTI|ASSISTENZA)\\b.*$").matches(upper)) return true

        if (upper.contains('_') && !upper.contains(' ')) return true
        if (Regex("^[A-Z0-9]{1,6}(?:[-_][A-Z0-9]{1,8}){2,}$").matches(upper)) return true
        if (Regex("^\\d{1,3}[A-Z]{1,3}$").matches(upper)) return true
        if (Regex("^(?:LIN|LINEA|BAY|BAIA|HUB|PRG|SORT|DEP|DEPOSITO|FILIALE|ZONA|ZONE|TRK|BOX|PLT|COLLO|COLLI)[-_: ]*\\d{1,4}[A-Z]?$").matches(upper)) return true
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
                    if (!road.isActive || RoadRoutingEngine.hasResolvableGeometry(road)) {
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
            mode = AiCallMode.GEOCODE_FALLBACK,
            bitmap = null,
            responseSchema = geocodeResponseSchemaJson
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

    private fun formatAndroidAddress(addr: Address): String {
        val street = listOf(
            addr.thoroughfare?.trim().orEmpty(),
            addr.subThoroughfare?.trim().orEmpty()
        ).filter { it.isNotBlank() }.joinToString(" ")
        val city = listOf(
            addr.postalCode?.trim().orEmpty(),
            addr.locality?.trim().orEmpty().ifBlank { addr.subAdminArea?.trim().orEmpty() }
        ).filter { it.isNotBlank() }.joinToString(" ")
        val combined = listOf(street, city).filter { it.isNotBlank() }.joinToString(", ")
        if (combined.isNotBlank()) return combined
        return addr.getAddressLine(0)?.trim().orEmpty()
    }

    /**
     * Real-time multi-source address lookup while user types:
     * 1. Learned local coordinate archive (matches offline too).
     * 2. Android native Geocoder (street + civic + CAP + city).
     * 3. OpenStreetMap Nominatim structured candidates.
     */
    @Suppress("DEPRECATION")
    suspend fun searchAddressCandidates(
        context: Context,
        query: String,
        isOnline: Boolean,
        nearLat: Double?,
        nearLng: Double?,
        learnedEntries: List<LearnedAddressEntity> = emptyList(),
        limit: Int = 5
    ): List<AddressLookupCandidate> {
        val trimmed = query.trim()
        if (trimmed.length < 4) return emptyList()
        val normalizedQueryKey = AddressNormalizer.normalizeKey(trimmed)
        val queryTokens = normalizedQueryKey.split(' ').filter { it.length >= 2 }

        val out = mutableListOf<AddressLookupCandidate>()

        fun addUnique(candidate: AddressLookupCandidate) {
            val candKey = AddressNormalizer.normalizeKey(candidate.displayAddress)
            val alreadyExists = out.any { existing ->
                val existingKey = AddressNormalizer.normalizeKey(existing.displayAddress)
                (candKey.isNotBlank() && candKey == existingKey) ||
                    (kotlin.math.abs(existing.latitude - candidate.latitude) < 1e-4 &&
                        kotlin.math.abs(existing.longitude - candidate.longitude) < 1e-4)
            }
            if (!alreadyExists) out.add(candidate)
        }

        if (queryTokens.isNotEmpty() && learnedEntries.isNotEmpty()) {
            learnedEntries
                .filter { entry ->
                    val entryText = entry.normalizedKey.ifBlank { AddressNormalizer.normalizeKey(entry.displayAddress) }
                    queryTokens.all { tok -> entryText.contains(tok) }
                }
                .take(limit)
                .forEach { entry ->
                    addUnique(
                        AddressLookupCandidate(
                            displayAddress = entry.displayAddress,
                            latitude = entry.latitude,
                            longitude = entry.longitude,
                            sourceLabel = "Archivio locale"
                        )
                    )
                }
        }

        if (!isOnline) {
            return out.take(limit)
        }

        val cleanQuery = RoadRoutingEngine.normalizeItalianAddress(trimmed).ifBlank { trimmed }

        val nativeHits: List<AddressLookupCandidate> = try {
            if (Geocoder.isPresent()) {
                val geocoder = Geocoder(context, Locale.ITALY)
                val addresses: List<Address> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    withTimeout(3_500L) {
                        suspendCancellableCoroutine { cont ->
                            try {
                                geocoder.getFromLocationName(cleanQuery, limit) { results ->
                                    if (cont.isActive) cont.resume(results)
                                }
                            } catch (_: Exception) {
                                if (cont.isActive) cont.resume(emptyList())
                            }
                        }
                    }
                } else {
                    withTimeout(3_500L) {
                        withContext(Dispatchers.IO) {
                            geocoder.getFromLocationName(cleanQuery, limit).orEmpty()
                        }
                    }
                }
                addresses.mapNotNull { addr ->
                    val label = formatAndroidAddress(addr)
                    if (label.isBlank()) null
                    else AddressLookupCandidate(
                        displayAddress = label,
                        latitude = addr.latitude,
                        longitude = addr.longitude,
                        sourceLabel = "Dispositivo"
                    )
                }
            } else emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        nativeHits.forEach(::addUnique)

        if (out.size < limit) {
            val nominatimHits = try {
                withTimeout(4_500L) {
                    RoadRoutingEngine.searchNominatimCandidates(
                        address = cleanQuery,
                        nearLat = nearLat,
                        nearLng = nearLng,
                        limit = limit
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            nominatimHits.forEach(::addUnique)
        }

        return out.take(limit)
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
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return bitmap
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxSide.toFloat()
        return bitmap.scale(
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun prepareOcrBitmap(bitmap: Bitmap): Bitmap {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return bitmap
        val maxSide = maxOf(bitmap.width, bitmap.height)
        return when {
            maxSide < 1100 -> {
                val targetMax = 1440f
                val scale = (targetMax / maxSide.toFloat()).coerceAtMost(2.5f)
                bitmap.scale(
                    (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            }
            maxSide > 1800 -> scaleBitmapIfNeeded(bitmap, 1800)
            else -> bitmap
        }
    }

    private fun enhanceBitmapForOcr(source: Bitmap): Bitmap {
        if (source.isRecycled || source.width <= 0 || source.height <= 0) return source
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val saturation = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.65f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        saturation.postConcat(contrastMatrix)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(saturation)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }

    private fun rotateBitmapForOcr(source: Bitmap, degrees: Float): Bitmap {
        if (source.isRecycled || degrees == 0f) return source
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun buildSpatialOcrText(textResult: Text): String {
        val blockLineGroups = textResult.textBlocks.mapNotNull { block ->
            val lines = block.lines.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                val clean = sanitizeLiveText(line.text)
                if (clean.isBlank()) return@mapNotNull null
                LiveOcrLineBox(
                    text = clean,
                    left = box.left.toFloat(),
                    top = box.top.toFloat(),
                    right = box.right.toFloat(),
                    bottom = box.bottom.toFloat()
                )
            }
            lines.takeIf { it.isNotEmpty() }
        }
        return buildSpatialOcrTextFromBlocks(blockLineGroups)
    }

    internal enum class AiCallMode(
        val primaryModel: String,
        val fallbackModel: String,
        val useThinkingMode: Boolean,
        val primaryThinkingLevel: String,
        val fallbackThinkingLevel: String,
        val maxOutputTokens: Int,
        val primaryTimeoutMs: Long,
        val fallbackTimeoutMs: Long
    ) {
        FIRST_PASS_LABEL_SCAN(
            primaryModel = GEMINI_PRIMARY_MODEL,
            fallbackModel = GEMINI_FALLBACK_MODEL,
            useThinkingMode = false,
            primaryThinkingLevel = "MINIMAL",
            fallbackThinkingLevel = "MINIMAL",
            maxOutputTokens = 1024,
            primaryTimeoutMs = 20_000L,
            fallbackTimeoutMs = 22_000L
        ),
        GEOCODE_FALLBACK(
            primaryModel = GEMINI_FALLBACK_MODEL,
            fallbackModel = GEMINI_PRIMARY_MODEL,
            useThinkingMode = false,
            primaryThinkingLevel = "MINIMAL",
            fallbackThinkingLevel = "MINIMAL",
            maxOutputTokens = 256,
            primaryTimeoutMs = 14_000L,
            fallbackTimeoutMs = 16_000L
        ),
        SECOND_ATTEMPT_RECHECK_IMAGE(
            primaryModel = GEMINI_PRIMARY_MODEL,
            fallbackModel = GEMINI_FALLBACK_MODEL,
            useThinkingMode = true,
            primaryThinkingLevel = "HIGH",
            fallbackThinkingLevel = "MEDIUM",
            maxOutputTokens = 4096,
            primaryTimeoutMs = 34_000L,
            fallbackTimeoutMs = 28_000L
        ),
        SECOND_ATTEMPT_RECHECK_TEXT(
            primaryModel = GEMINI_PRIMARY_MODEL,
            fallbackModel = GEMINI_FALLBACK_MODEL,
            useThinkingMode = true,
            primaryThinkingLevel = "MEDIUM",
            fallbackThinkingLevel = "MEDIUM",
            maxOutputTokens = 2048,
            primaryTimeoutMs = 28_000L,
            fallbackTimeoutMs = 24_000L
        )
    }

    companion object {
        private val CONTROL_CHARS_RX = Regex("[\\p{Cntrl}\\uFFFD]+")
        private val MULTI_SPACE_RX = Regex("\\s{2,}")
        private val OCR_CAP_LOOKALIKE_RX = Regex(
            "(^|[\\s,;:-]|IT-)([0-9OIlSB]{5})(?=\\s*[-,]?\\s*(?!(?:KG|GR|GRAMMI|CM|MM|PZ|PEZZI|COLL[OI]|ORDINE|ORDER|RIF|LDV|AWB|EUR|EURO)\\b)[A-Za-zÀ-ÿ]{3,}|\\s*$)"
        )
        private val OCR_STANDALONE_CAP_RX = Regex("^\\s*(?:IT-)?(\\d{5})\\s*$")
        private val OCR_CITY_LINE_RX = Regex(
            "^[A-Za-zÀ-ÿ'\\-\\s.]{2,30}(?:\\s*\\([A-Za-z]{2}\\)|\\s+[A-Z]{2})?\\s*$"
        )
        private val OCR_CITY_BEFORE_CAP_RX = Regex(
            "(?im)^(\\s*)([A-Za-zÀ-ÿ'\\-\\s]{2,28}(?:\\s*\\([A-Za-z]{2}\\))?)\\s+(?:IT-)?(\\d{5})(\\s*(?:[-•,|].*)?)$"
        )
        private val LIVE_PHONE_RX = Regex("(?<!\\d)(?:\\+39|0039)?\\s*(?:3\\d{2}|0\\d{1,3})[\\s\\-\\.]?\\d{3,4}[\\s\\-\\.]?\\d{3,4}(?!\\d)")
        private val LIVE_STREET_RX = Regex(
            "(?i)(?:\\b(?:via|viale|v1a|v14|vla|v!a|v1ale|via1e|piazza|p1azza|piazzetta|piazzale|corso|c0rso|strada|vicolo|vico|largo|lungomare|lungotevere|lungarno|circonvallazione|salita|discesa|traversa|localita|località|frazione|borgata|borgo|contrada|regione|rione|rotonda|galleria|corte|cascina|parco|residence|calle|fondamenta|zona\\s+ind(?:ustriale)?)|(?:^|\\s)(?:(?:v\\.le|v\\.lo|vle|vlo|p\\.zza|p\\.za|p\\.tta|p\\.le|pza|pzza|ple|c\\.so|c/so|cso|l\\.go|lgo|str\\.|vic\\.|trav\\.|loc\\.|fraz\\.|c\\.da|cda|reg\\.|borg\\.|casc\\.)(?:\\s|\\b|$)|(?:s\\.s\\.|s\\.p\\.|s\\.r\\.|ss\\s?\\d+|sp\\s?\\d+|sr\\s?\\d+)(?=\\s|\\d|$))|(?:^|[:\\-,]\\s*)v[./]\\s*[A-Za-zÀ-ÿ]).*"
        )
        private val LIVE_CAP_RX = Regex(
            "(?:IT-)?\\b\\d{5}(?:\\s*[-,]\\s*|\\s+)(?!(?:KG|GR|GRAMMI|CM|MM|PZ|PEZZI|COLL[OI]|ORDINE|ORDER|RIF|LDV|AWB|EUR|EURO)\\b)[A-Za-zÀ-ÿ'\\s()/-]{2,}"
        )
        private val LIVE_SENDER_HDR_RX = Regex(
            "^\\s*(?:(?:DATI\\s+MITTENTE|RIF\\.?\\s*MITTENTE|MITTENTE|MITT\\.?|SPEDITORE|SPEDITO\\s+DA|INVIATO\\s+DA|ORDINE\\s+DA|RETURN\\s+TO|RESO\\s+A|RESTITUIRE\\s+A|IN\\s+CASO\\s+DI\\s+MANCATA\\s+CONSEGNA|SE\\s+NON\\s+RECAPITATO|SENDER|SHIPPER|PARTENZA)(?:\\s*[:\\-]|\\s+|$)|(?:FROM|DA|RESO)(?:\\s*[:\\-]|\\s*$))",
            RegexOption.IGNORE_CASE
        )
        private val LIVE_SENDER_CORP_RX = Regex(
            "(?i)\\b(s\\.r\\.l\\.?|srl|s\\.p\\.a\\.?|spa|s\\.a\\.s\\.?|snc|logistic|logistica|magazzino|filiale|deposito|piattaforma|smistamento|warehouse|fulfillment|amazon|zalando|vinted|ebay|temu|shein|p\\.?\\s*iva|servizio\\s+clienti|assistenza|sede\\s+legale|res[oi]|return|hub)\\b"
        )
        private val LIVE_RECIPIENT_HDR_RX = Regex(
            "^\\s*(?:(?:INDIRIZZO\\s+DI\\s+CONSEGNA|INDIRIZZO\\s+DI\\s+SPEDIZIONE|PRESSO\\s+DESTINATARIO|CONSEGNA\\s+PRESSO|DESTINATARIO|DESTINAZIONE|DEST\\.?\\s*MERCE|DEST\\.?|CONSEGNARE\\s+A|CONSEGNA\\s+A|SPEDIRE\\s+A|SHIP\\s+TO|DELIVER\\s+TO|RECIPIENT|SPETT\\.?LE)(?:\\s*[:\\-]|\\s+|$)|(?:CONSEGNA|DEST|A|TO|C\\.A\\.|ATT\\.?NE)(?:\\s*[:\\-]|\\s*$))",
            RegexOption.IGNORE_CASE
        )
        private val LIVE_TRACKING_TOKEN_RX = Regex("""[A-Z0-9\-\.\$/\+%]{9,18}""")
        private val LIVE_DEST_PREFIX_RX = Regex(
            "(?i)^\\s*(?:DESTINATARIO|DEST\\.?|CONSEGNA\\s+A|SHIP\\s+TO|TO|A)\\s*[:\\-]\\s*"
        )

        internal fun buildSpatialOcrTextFromBlocks(blocks: List<List<LiveOcrLineBox>>): String {
            if (blocks.isEmpty()) return ""
            val orderedBlocks = blocks
                .filter { it.isNotEmpty() }
                .sortedWith(
                    compareBy<List<LiveOcrLineBox>>(
                        { blk -> blk.minOf { minOf(it.top, it.bottom) } },
                        { blk -> blk.minOf { minOf(it.left, it.right) } }
                    )
                )

            return orderedBlocks.mapNotNull { blockLines ->
                val sortedLines = blockLines.sortedWith(
                    compareBy<LiveOcrLineBox>(
                        { minOf(it.top, it.bottom) },
                        { minOf(it.left, it.right) }
                    )
                )
                val mergedRows = mutableListOf<LiveOcrLineBox>()
                for (cur in sortedLines) {
                    val curTop = minOf(cur.top, cur.bottom)
                    val curBottom = maxOf(cur.top, cur.bottom)
                    val curLeft = minOf(cur.left, cur.right)
                    val curRight = maxOf(cur.left, cur.right)
                    val curH = (curBottom - curTop).coerceAtLeast(8f)
                    val curCy = (curTop + curBottom) * 0.5f

                    val last = mergedRows.lastOrNull()
                    if (last != null) {
                        val lastTop = minOf(last.top, last.bottom)
                        val lastBottom = maxOf(last.top, last.bottom)
                        val lastH = (lastBottom - lastTop).coerceAtLeast(8f)
                        val lastCy = (lastTop + lastBottom) * 0.5f
                        val minH = minOf(curH, lastH)
                        val horizGap = curLeft - maxOf(last.left, last.right)
                        val sameVisualRow = kotlin.math.abs(curCy - lastCy) <= minH * 0.45f
                        val closeAdjacent = horizGap >= -minH * 0.5f && horizGap <= minH * 2.2f
                        if (sameVisualRow && closeAdjacent) {
                            mergedRows[mergedRows.lastIndex] = LiveOcrLineBox(
                                text = "${last.text.trim()} ${cur.text.trim()}",
                                left = minOf(last.left, curLeft),
                                top = minOf(lastTop, curTop),
                                right = maxOf(last.right, curRight),
                                bottom = maxOf(lastBottom, curBottom)
                            )
                            continue
                        }
                    }
                    mergedRows += cur.copy(
                        left = curLeft,
                        top = curTop,
                        right = curRight,
                        bottom = curBottom
                    )
                }
                mergedRows.joinToString("\n") { it.text }.takeIf { it.isNotBlank() }
            }.joinToString("\n\n")
        }

        internal fun normalizeOcrTextForItalianLabel(rawText: String): String {
            if (rawText.isBlank()) return ""
            var fixed = rawText
                .replace(Regex("(?i)\\b(?:V1a|V14|Vla|V!a)\\b"), "Via")
                .replace(Regex("(?i)\\b(?:V1ale|Via1e)\\b"), "Viale")
                .replace(Regex("(?i)\\bP1azza\\b"), "Piazza")
                .replace(Regex("(?i)\\bC0rso\\b"), "Corso")
            fixed = OCR_CAP_LOOKALIKE_RX.replace(fixed) { mr ->
                val prefix = mr.groupValues[1]
                val rawCap = mr.groupValues[2]
                val realDigits = rawCap.count { it.isDigit() }
                if (realDigits >= 3) {
                    val repaired = rawCap.map { ch ->
                        when (ch) {
                            'O' -> '0'
                            'I', 'l' -> '1'
                            'S' -> '5'
                            'B' -> '8'
                            else -> ch
                        }
                    }.joinToString("")
                    "$prefix$repaired"
                } else {
                    mr.value
                }
            }
            fixed = OCR_CITY_BEFORE_CAP_RX.replace(fixed) { mr ->
                val indent = mr.groupValues[1]
                val city = mr.groupValues[2].trim()
                val cap = mr.groupValues[3]
                val trailing = mr.groupValues[4]
                val isStreetWord = LIVE_STREET_RX.containsMatchIn(city)
                val isNoiseWord = Regex("(?i)\\b(?:PESO|ORDINE|ORDER|FATTURA|COLLO|DATA|TEL|CELL|CITOFONO|PIANO|SCALA)\\b").containsMatchIn(city)
                if (!isStreetWord && !isNoiseWord) {
                    "$indent$cap $city$trailing"
                } else {
                    mr.value
                }
            }

            // Merge split standalone CAP + City lines (common on thermal shipping labels)
            val lines = fixed.lines()
            val merged = ArrayList<String>(lines.size)
            val noiseCityRx = Regex("(?i)\\b(?:MITTENTE|DESTINATARIO|PESO|ORDINE|ORDER|FATTURA|COLLO|DATA|TEL|CELL|ITALIA|ITALY)\\b")
            var idx = 0
            while (idx < lines.size) {
                val cur = lines[idx].trim()
                val capOnlyMatch = OCR_STANDALONE_CAP_RX.matchEntire(cur)
                if (capOnlyMatch != null) {
                    val nextNonBlankIdx = ((idx + 1) until minOf(idx + 3, lines.size))
                        .firstOrNull { lines[it].trim().isNotEmpty() }
                    val nextLine = nextNonBlankIdx?.let { lines[it].trim() }.orEmpty()
                    if (nextNonBlankIdx != null &&
                        OCR_CITY_LINE_RX.matches(nextLine) &&
                        !LIVE_STREET_RX.containsMatchIn(nextLine) &&
                        !noiseCityRx.containsMatchIn(nextLine) &&
                        nextLine.count { it.isLetter() } >= 2
                    ) {
                        merged.add("${capOnlyMatch.groupValues[1]} $nextLine")
                        idx = nextNonBlankIdx + 1
                        continue
                    }
                }
                if (OCR_CITY_LINE_RX.matches(cur) &&
                    !LIVE_STREET_RX.containsMatchIn(cur) &&
                    !noiseCityRx.containsMatchIn(cur) &&
                    cur.count { it.isLetter() } >= 2
                ) {
                    val nextNonBlankIdx = ((idx + 1) until minOf(idx + 3, lines.size))
                        .firstOrNull { lines[it].trim().isNotEmpty() }
                    val nextLine = nextNonBlankIdx?.let { lines[it].trim() }.orEmpty()
                    val nextCapMatch = OCR_STANDALONE_CAP_RX.matchEntire(nextLine)
                    if (nextNonBlankIdx != null && nextCapMatch != null) {
                        merged.add("${nextCapMatch.groupValues[1]} $cur")
                        idx = nextNonBlankIdx + 1
                        continue
                    }
                }
                merged.add(lines[idx])
                idx++
            }
            return merged.joinToString("\n")
        }

        internal fun extractBestTrackingCode(rawText: String): String {
            if (rawText.isBlank()) return ""
            val trackingLineHintRx = Regex("(?i)\\b(?:CODE\\s*39|BARCODE|TRACKING|CODICE|LDV|AWB|SPEDIZIONE|RACC\\.?|RACCOMANDATA|ATTI)\\b")
            val skipAddressOrNoiseRx = Regex(
                "(?i)\\b(?:VIA|VIALE|PIAZZA|CORSO|STRADA|VICOLO|LARGO|TORINO|MILANO|ROMA|NAPOLI|FIRENZE|BOLOGNA|DESTINATARIO|MITTENTE|CITOFONO|INTERNO|P\\.?IVA|PESO|ORDINE|FATTURA)\\b"
            )
            val phoneLineRx = Regex("(?i)^\\s*(?:TEL|CELL|FAX|PHONE)\\b")
            val delimitedCode39Rx = Regex("""\*([A-Z0-9\-\.\$/\+% ]{6,20})\*""")
            val upuS10Rx = Regex("""^[A-Z0-9]{2}[0-9OILSBZG]{9}[A-Z]{2}$""")
            val tokenRx = Regex("""[A-Z0-9\-\.\$/\+%]{9,18}""")

            val scoredCandidates = mutableListOf<Pair<String, Int>>()

            for (rawLine in rawText.lines()) {
                val line = rawLine.trim()
                if (line.isBlank()) continue
                val upperLine = line.uppercase(Locale.ROOT)
                val hasTrackingHint = trackingLineHintRx.containsMatchIn(upperLine)
                val isAddrLikeLine = skipAddressOrNoiseRx.containsMatchIn(upperLine) || phoneLineRx.containsMatchIn(upperLine)

                delimitedCode39Rx.findAll(upperLine).forEach { m ->
                    val clean = Code39Encoder.sanitizeCode39(m.groupValues[1].replace(" ", "")).take(16)
                    if (clean.length >= 8 && clean.count { it.isDigit() } >= 4) {
                        scoredCandidates += clean to (300 + clean.length * 4)
                    }
                }

                // Join spaced digit/code groups ONLY on dedicated tracking-hint lines or standalone code lines
                val compactLine = upperLine.replace(" ", "")
                if ((hasTrackingHint || !isAddrLikeLine) && upuS10Rx.matches(compactLine)) {
                    val repairedUpu = buildString {
                        append(compactLine.substring(0, 2))
                        compactLine.substring(2, 11).forEach { ch ->
                            append(
                                when (ch) {
                                    'O' -> '0'
                                    'I', 'L' -> '1'
                                    'S' -> '5'
                                    'B' -> '8'
                                    'Z' -> '2'
                                    'G' -> '6'
                                    else -> ch
                                }
                            )
                        }
                        append(compactLine.substring(11, 13))
                    }
                    if (repairedUpu.substring(2, 11).all { it.isDigit() }) {
                        scoredCandidates += repairedUpu to (260 + if (hasTrackingHint) 40 else 0)
                    }
                }

                tokenRx.findAll(upperLine).forEach { m ->
                    val rawTok = m.value
                    val digitCount = rawTok.count { it.isDigit() }
                    val letterCount = rawTok.count { it.isLetter() }
                    if (digitCount < 4) return@forEach
                    if (LIVE_PHONE_RX.matches(rawTok)) return@forEach
                    if (Regex("""^\d{2}/\d{2}/\d{2,4}$""").matches(rawTok)) return@forEach
                    if (isAddrLikeLine && !hasTrackingHint && digitCount < 8) return@forEach

                    val normalizedTok = if (upuS10Rx.matches(rawTok)) {
                        buildString {
                            append(rawTok.substring(0, 2))
                            rawTok.substring(2, 11).forEach { ch ->
                                append(
                                    when (ch) {
                                        'O' -> '0'
                                        'I', 'L' -> '1'
                                        'S' -> '5'
                                        'B' -> '8'
                                        'Z' -> '2'
                                        'G' -> '6'
                                        else -> ch
                                    }
                                )
                            }
                            append(rawTok.substring(11, 13))
                        }
                    } else if (rawTok.length in 12..15 && digitCount >= 9 && letterCount <= 3 && !rawTok.contains('/')) {
                        // Numeric-dominant barcode OCR text repair: only repair clear O/I/L inside numeric spans
                        rawTok.map { ch ->
                            when (ch) {
                                'O' -> '0'
                                'I', 'L' -> '1'
                                else -> ch
                            }
                        }.joinToString("")
                    } else {
                        rawTok
                    }

                    var score = digitCount * 8
                    if (normalizedTok.length == 13) score += 60
                    else if (normalizedTok.length in 11..15) score += 30
                    if (upuS10Rx.matches(normalizedTok)) score += 90
                    if (hasTrackingHint) score += 50
                    if (normalizedTok.all { it.isDigit() } && normalizedTok.length == 13) score += 45
                    if (isAddrLikeLine && !hasTrackingHint) score -= 40
                    if (letterCount > 6 && !hasTrackingHint && !upuS10Rx.matches(normalizedTok)) score -= 35
                    if (score > 0) {
                        scoredCandidates += normalizedTok.take(16) to score
                    }
                }

                // Fallback for spaced tracking on explicit tracking-hint lines (e.g. "CODE39: 8800 1122 3344 5")
                if (hasTrackingHint) {
                    val afterHint = upperLine.substringAfter(':').replace(" ", "")
                    tokenRx.findAll(afterHint).forEach { m ->
                        val tok = m.value
                        if (tok.count { it.isDigit() } >= 6) {
                            scoredCandidates += tok.take(16) to (140 + tok.count { it.isDigit() } * 6)
                        }
                    }
                }
            }

            return scoredCandidates
                .maxByOrNull { it.second }
                ?.first
                ?.take(16)
                .orEmpty()
        }

        internal fun buildGeminiGenerationConfigJson(
            maxOutputTokens: Int,
            responseSchema: JSONObject? = null,
            useThinkingMode: Boolean = false,
            thinkingLevel: String = if (useThinkingMode) "MEDIUM" else "MINIMAL"
        ): JSONObject = JSONObject().apply {
            put("responseMimeType", "application/json")
            put("maxOutputTokens", maxOutputTokens)
            if (!useThinkingMode) {
                put("temperature", 0.1)
            }
            if (responseSchema != null) {
                put("responseSchema", responseSchema)
            }
            put("thinkingConfig", JSONObject().apply {
                put("thinkingLevel", if (useThinkingMode) thinkingLevel else "MINIMAL")
            })
        }

        internal fun isNonTransientAiKeyHttpError(statusCode: Int, errMsg: String): Boolean {
            if (statusCode == 401 || statusCode == 403) return true
            if (statusCode != 400) return false
            return errMsg.contains("API key", ignoreCase = true) ||
                errMsg.contains("API_KEY", ignoreCase = true) ||
                errMsg.contains("key not valid", ignoreCase = true) ||
                errMsg.contains("unregistered callers", ignoreCase = true) ||
                errMsg.contains("permission", ignoreCase = true)
        }

        internal fun sanitizeLiveText(raw: String): String {
            return raw
                .replace(CONTROL_CHARS_RX, " ")
                .replace(MULTI_SPACE_RX, " ")
                .trim()
        }

        fun createShippingBarcodeScanner(): BarcodeScanner {
            val options = BarcodeScannerOptions.Builder()
                .setBarcodeFormats(
                    Barcode.FORMAT_CODE_39,
                    Barcode.FORMAT_CODE_128,
                    Barcode.FORMAT_ITF,
                    Barcode.FORMAT_EAN_13,
                    Barcode.FORMAT_EAN_8,
                    Barcode.FORMAT_CODABAR,
                    Barcode.FORMAT_QR_CODE,
                    Barcode.FORMAT_DATA_MATRIX
                )
                .build()
            return BarcodeScanning.getClient(options)
        }

        fun thinkingLevelForBudget(budget: Int): String = when {
            budget <= 0 -> "MINIMAL"
            budget <= 384 -> "LOW"
            budget <= 896 -> "MEDIUM"
            else -> "HIGH"
        }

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
