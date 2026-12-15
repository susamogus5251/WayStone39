package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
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

    private val offlineRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val offlineBarcodeScanner: BarcodeScanner by lazy {
        createShippingBarcodeScanner()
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
                    put("description", "Shipping barcode/tracking/CODE39 string (9-20 chars 0-9 A-Z - . $ / + %). Empty if absent. Never put phone numbers or dates here.")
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
                    put("description", "ONLY final RECEIVER (DESTINATARIO/A/TO/CONSEGNA/SHIP TO/DELIVER TO) Italian delivery street, civic number, CAP, city. No recipient name, no phone, no intercom/scala/piano notes inside address. Empty string if absent or uncertain. STRICTLY IGNORE sender/return/hub/depot/carrier addresses.")
                })
                put("recipientName", JSONObject().apply {
                    put("type", "STRING")
                    put("description", "ONLY final receiver person or company name (no phone numbers, no intercom/scala notes, no carrier names). Empty if absent; strictly ignore sender/company/carrier names in MITTENTE/FROM/DA/RESO.")
                })
                put("phoneNumber", JSONObject().apply {
                    put("type", "STRING")
                    put("description", "ONLY receiver phone number; empty if absent or if only sender/customer-service toll-free phone appears.")
                })
                put("details", JSONObject().apply {
                    put("type", "STRING")
                    put("description", "ONLY useful courier delivery notes for receiver drop-off (citofono, campanello, piano, scala, int, cancello, portineria, custode, presso/c/o, contrassegno, orario). Empty if none; strictly ignore sender data, weights, dimensions, dates, bay/line/hub/depot codes, VAT/P.IVA, order/invoice/SKU/tracking numbers, emails, URLs.")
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
        primaryThinkingBudget: Int = 256,
        imageMaxDim: Int = 768,
        jpegQuality: Int = 82
    ): String {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) throw MissingPersonalAiKeyException()

        val imageBase64: String? = if (bitmap != null) {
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

    private suspend fun scanBarcodesOnBitmapSafe(bitmap: Bitmap): List<Barcode> {
        return runCatching {
            val image = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { cont ->
                offlineBarcodeScanner.process(image)
                    .addOnSuccessListener { barcodes -> cont.resume(barcodes) }
                    .addOnFailureListener { cont.resume(emptyList()) }
            }
        }.getOrDefault(emptyList())
    }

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

        val localBarcodes = scanBarcodesOnBitmapSafe(bitmap)
        val localScannedCode = pickBestShippingBarcode(localBarcodes)
        val barcodeHint = if (localScannedCode.isNotBlank()) {
            " Barcode 1D/2D rilevato localmente: \"$localScannedCode\"."
        } else ""

        val compactPrompt =
            "Estrai etichetta corriere IT JSON separando rigorosamente ogni categoria. REGOLA CRITICA: estrai SOLO il vero DESTINATARIO finale (DEST/DESTINATARIO/CONSEGNA A/SHIP TO/DELIVER TO). " +
                "IGNORA COMPLETAMENTE mittente, reso, magazzino, filiale, hub, corriere, servizio clienti (MITTENTE/MITT/DA/FROM/SPEDITORE/RESO/RETURN/HUB/DEPOSITO): se visibile solo il mittente lascia address vuoto. " +
                "code39 (codice spedizione/CODE39 9-20 car 0-9 A-Z - . $ / + %, MAI numeri telefono/date; segnala ambigui 0/O 1/I 5/S 8/B); " +
                "parcelType (RACCOMANDATA se Racc/A.R./Atti Giudiziari/AG/Posta1/4 else PACCO); " +
                "address (SOLO via/viale/piazza/corso + civico + CAP + citta del destinatario, ZERO nome/telefono/citofono/scala dentro address, MAI solo il comune); " +
                "recipientName (SOLO nome persona o azienda destinataria, senza Tel/note/corriere); " +
                "phoneNumber (SOLO tel destinatario, preferisci cellulare 3xx, no numeri verdi/mittente); " +
                "details (SOLO citofono/campanello/piano/scala/int/cancello/portineria/presso/contrassegno/orario consegna; IGNORA peso, misure, date, colli, ordine, fattura, P.IVA, CF, codici baia/linea/hub/sort, email, siti)." +
                barcodeHint

        val jsonText = callPersonalGeminiJson(
            apiKey = personalApiKey,
            promptText = compactPrompt,
            bitmap = bitmap,
            responseSchema = labelResponseSchemaJson,
            maxOutputTokens = 512,
            primaryThinkingBudget = 256,
            imageMaxDim = 1280,
            jpegQuality = 88
        )
        if (jsonText.isBlank()) {
            throw IllegalStateException("Risposta AI vuota durante l'analisi dell'etichetta.")
        }
        val obj = extractJsonObject(jsonText)
            ?: throw IllegalStateException("Formato risposta AI non valido.")
        val aiRawCode = obj.optString("code39", "").uppercase(Locale.ROOT).trim()
        val finalCode = when {
            localScannedCode.isNotBlank() && (aiRawCode.isBlank() || aiRawCode == "0000000000000") -> localScannedCode
            localScannedCode.isNotBlank() && localScannedCode.length == 13 && aiRawCode.length != 13 -> localScannedCode
            else -> aiRawCode
        }
        val ambiguousArr = obj.optJSONArray("ambiguous") ?: JSONArray()
        val ambiguousList = if (localScannedCode.isNotBlank() && finalCode == localScannedCode) {
            emptyList()
        } else {
            (0 until ambiguousArr.length()).mapNotNull { i ->
                val item = ambiguousArr.optJSONObject(i) ?: return@mapNotNull null
                val idx = item.optInt("index", -1)
                val alts = item.optString("alternatives", "")
                if (idx in finalCode.indices && alts.isNotBlank()) {
                    AmbiguousChar(idx, finalCode[idx], alts)
                } else null
            }
        }

        return postSanitizeScanResult(
            LabelScanResult(
                code39 = finalCode,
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

    /**
     * Deep second-attempt AI analysis & correction pass:
     * - When [bitmap] is present, sends higher-detail JPEG (1280px, quality 90) and deeper thinking (1024)
     *   with diagnostic hints about what failed or remained unlocated in pass 1.
     * - When [bitmap] is null (manual stop or stop without photo), normalizes and reconstructs
     *   the Italian delivery address from text hints near [nearLat]/[nearLng].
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

        val jsonText = callPersonalGeminiJson(
            apiKey = personalApiKey,
            promptText = prompt,
            bitmap = bitmap,
            responseSchema = labelResponseSchemaJson,
            maxOutputTokens = if (bitmap != null) 768 else 384,
            primaryThinkingBudget = if (bitmap != null) 1024 else 512,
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

    data class SpatialOcrBlock(
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val lines: List<SpatialOcrLine> = emptyList()
    )

    data class SpatialOcrLine(
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    ) {
        val height: Int get() = (bottom - top).coerceAtLeast(1)
        val centerY: Float get() = (top + bottom) / 2f
    }

    internal fun reconstructSpatialTextFromBlocks(blocks: List<SpatialOcrBlock>): String {
        if (blocks.isEmpty()) return ""
        val validBlocks = blocks.filter { it.text.isNotBlank() || it.lines.isNotEmpty() }
        if (validBlocks.isEmpty()) return ""

        // Cluster blocks into visual horizontal Y-bands without integer-division boundary cliffs
        val byTop = validBlocks.sortedWith(compareBy<SpatialOcrBlock> { it.top }.thenBy { it.left })
        val visualBands = mutableListOf<MutableList<SpatialOcrBlock>>()
        for (b in byTop) {
            val lineH = b.lines.minOfOrNull { it.height } ?: (b.bottom - b.top).coerceAtLeast(24)
            val currentBand = visualBands.lastOrNull()
            if (currentBand != null) {
                val anchor = currentBand.first()
                val anchorH = anchor.lines.minOfOrNull { it.height } ?: (anchor.bottom - anchor.top).coerceAtLeast(24)
                val tolerance = maxOf(lineH, anchorH, 24) * 0.65f
                if (kotlin.math.abs(b.top - anchor.top) <= tolerance) {
                    currentBand.add(b)
                    continue
                }
            }
            visualBands.add(mutableListOf(b))
        }
        val sortedBlocks = visualBands.flatMap { band -> band.sortedBy { it.left } }

        val blockStrings = sortedBlocks.mapNotNull { block ->
            val blockLines = block.lines.filter { it.text.isNotBlank() }
            if (blockLines.isEmpty()) {
                block.text.trim().takeIf { it.isNotBlank() }
            } else {
                val ordered = blockLines.sortedWith(compareBy<SpatialOcrLine> { it.top }.thenBy { it.left })
                val rows = mutableListOf<MutableList<SpatialOcrLine>>()
                for (ln in ordered) {
                    val lastRow = rows.lastOrNull()
                    if (lastRow != null) {
                        val ref = lastRow.first()
                        val yDiff = kotlin.math.abs(ln.centerY - ref.centerY)
                        val minH = minOf(ln.height, ref.height).toFloat().coerceAtLeast(1f)
                        val rowRight = lastRow.maxOf { it.right }
                        val rowLeft = lastRow.minOf { it.left }
                        val overlapX = minOf(ln.right, rowRight) - maxOf(ln.left, rowLeft)
                        val xGap = (ln.left - rowRight).toFloat()
                        // Merge horizontally adjacent fragments on the same row (e.g. CAP + City or street + civic)
                        if (yDiff <= minH * 0.58f && overlapX <= minH * 0.6f && xGap <= minH * 6.5f) {
                            lastRow.add(ln)
                            continue
                        }
                    }
                    rows.add(mutableListOf(ln))
                }
                rows.joinToString("\n") { row ->
                    row.sortedBy { it.left }
                        .joinToString(" ") { it.text.trim() }
                        .replace(MULTI_SPACE_RX, " ")
                        .trim()
                }.takeIf { it.isNotBlank() }
            }
        }
        return blockStrings.joinToString("\n\n")
    }

    private fun buildSpatialOcrText(result: Text): String {
        val blocks = result.textBlocks.mapNotNull { block ->
            val rect = block.boundingBox ?: return@mapNotNull null
            val lines = block.lines.mapNotNull { line ->
                val lb = line.boundingBox ?: return@mapNotNull null
                val txt = line.text.trim()
                if (txt.isBlank()) return@mapNotNull null
                SpatialOcrLine(txt, lb.left, lb.top, lb.right, lb.bottom)
            }
            val txt = block.text.trim()
            if (txt.isBlank() && lines.isEmpty()) return@mapNotNull null
            SpatialOcrBlock(txt, rect.left, rect.top, rect.right, rect.bottom, lines)
        }
        val spatial = reconstructSpatialTextFromBlocks(blocks)
        return spatial.ifBlank {
            result.textBlocks
                .mapNotNull { it.text.trim().takeIf { t -> t.isNotBlank() } }
                .joinToString("\n\n")
                .ifBlank { result.text }
        }
    }

    private suspend fun recognizeTextAndBarcodes(image: InputImage): Pair<List<Barcode>, String> = coroutineScope {
        val barcodeDeferred = async {
            runCatching {
                suspendCancellableCoroutine { cont ->
                    offlineBarcodeScanner.process(image)
                        .addOnSuccessListener { barcodes -> cont.resume(barcodes) }
                        .addOnFailureListener { cont.resume(emptyList()) }
                }
            }.getOrDefault(emptyList())
        }
        val textDeferred = async {
            suspendCancellableCoroutine { cont ->
                offlineRecognizer.process(image)
                    .addOnSuccessListener { result ->
                        cont.resume(buildSpatialOcrText(result))
                    }
                    .addOnFailureListener { exc -> cont.resumeWithException(exc) }
            }
        }
        barcodeDeferred.await() to textDeferred.await()
    }

    private fun scoreOcrExtraction(parsed: LabelScanResult, rawText: String): Int {
        var score = 0
        val hasAddr = parsed.address.isNotBlank() && !AddressNormalizer.isPlaceholderAddress(parsed.address)
        if (hasAddr) {
            score += 60
            val hasComma = parsed.address.contains(',')
            val hasCap = Regex("\\b\\d{5}\\b").containsMatchIn(parsed.address)
            val hasDigit = parsed.address.any { it.isDigit() }
            if (hasComma) score += 18
            if (hasCap) score += 12
            if (hasDigit) score += 10
        }
        if (parsed.recipientName.isNotBlank()) score += 12
        if (parsed.phoneNumber.isNotBlank()) score += 6
        if (parsed.code39.isNotBlank()) score += 8
        score += (rawText.length / 60).coerceIn(0, 6)
        return score
    }

    private fun createUpscaledBitmapForOcr(source: Bitmap): Bitmap? {
        val maxSide = maxOf(source.width, source.height)
        if (maxSide >= 1100 || maxSide < 60) return null
        val factor = (1400f / maxSide.toFloat()).coerceIn(1.25f, 2.25f)
        val dstW = (source.width * factor).toInt().coerceAtMost(1600).coerceAtLeast(1)
        val dstH = (source.height * factor).toInt().coerceAtMost(1600).coerceAtLeast(1)
        return try {
            source.scale(dstW, dstH, true)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun createContrastEnhancedBitmap(source: Bitmap): Bitmap? {
        return try {
            val width = source.width.coerceAtLeast(1)
            val height = source.height.coerceAtLeast(1)
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val contrast = 1.65f
            val translate = (-0.5f * contrast + 0.5f) * 255f - 18f
            val cm = ColorMatrix().apply {
                setSaturation(0f)
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            contrast, 0f, 0f, 0f, translate,
                            0f, contrast, 0f, 0f, translate,
                            0f, 0f, contrast, 0f, translate,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            val paint = Paint().apply {
                isFilterBitmap = true
                colorFilter = ColorMatrixColorFilter(cm)
            }
            canvas.drawBitmap(source, 0f, 0f, paint)
            out
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun analyzeLabelOffline(bitmap: Bitmap): LabelScanResult {
        var bestBarcodes = emptyList<Barcode>()
        var bestBarcodeScore = 0
        var bestParsed: LabelScanResult? = null
        var bestScore = Int.MIN_VALUE
        var bestRotation = 0

        suspend fun evaluatePass(bmp: Bitmap, rotation: Int): Int {
            val image = InputImage.fromBitmap(bmp, rotation)
            val (barcodes, rawText) = recognizeTextAndBarcodes(image)
            if (barcodes.isNotEmpty()) {
                val topScore = scoreShippingBarcodeList(barcodes)
                if (bestBarcodes.isEmpty() || topScore > bestBarcodeScore) {
                    bestBarcodes = barcodes
                    bestBarcodeScore = topScore
                }
            }
            val parsed = parseTextOffline(rawText)
            val score = scoreOcrExtraction(parsed, rawText)
            if (score > bestScore) {
                bestScore = score
                bestParsed = parsed
                bestRotation = rotation
            }
            return score
        }

        // Pass 1: native orientation (zero-copy)
        evaluatePass(bitmap, 0)

        // Pass 2..4: zero-copy orientation fallback if pass 1 did not yield a complete street+CAP+city address
        if (bestScore < 90) {
            for (rot in intArrayOf(90, 270, 180)) {
                val score = evaluatePass(bitmap, rot)
                if (score >= 98) break
            }
        }

        // Pass 5: upscale small cropped labels (< 1100px) so ML Kit reads tiny print sharply
        if (bestScore < 100 && maxOf(bitmap.width, bitmap.height) in 60..1099) {
            val upscaled = withContext(Dispatchers.Default) {
                createUpscaledBitmapForOcr(bitmap)
            }
            if (upscaled != null) {
                try {
                    evaluatePass(upscaled, bestRotation)
                } finally {
                    if (upscaled !== bitmap && !upscaled.isRecycled) upscaled.recycle()
                }
            }
        }

        // Pass 6: thermal-label grayscale contrast enhancement fallback if address/CAP/details still incomplete
        if (bestScore < 98) {
            val enhanced = withContext(Dispatchers.Default) {
                createContrastEnhancedBitmap(bitmap)
            }
            if (enhanced != null) {
                try {
                    evaluatePass(enhanced, bestRotation)
                } finally {
                    if (!enhanced.isRecycled) enhanced.recycle()
                }
            }
        }

        val finalParsed = bestParsed ?: parseTextOffline("")
        val scannedCode = pickBestShippingBarcode(bestBarcodes)
        return if (scannedCode.isNotBlank()) {
            finalParsed.copy(
                code39 = scannedCode,
                ambiguousChars = emptyList()
            )
        } else {
            finalParsed
        }
    }

    private fun scoreShippingBarcodeList(barcodes: List<Barcode>): Int {
        return barcodes.maxOfOrNull { barcode ->
            val raw = sanitizeLiveText(barcode.rawValue ?: barcode.displayValue.orEmpty())
            if (raw.isBlank() ||
                raw.startsWith("http://", ignoreCase = true) ||
                raw.startsWith("https://", ignoreCase = true)
            ) {
                0
            } else {
                val clean = Code39Encoder.sanitizeCode39(raw).take(20)
                if (clean.length < 6) 0 else scoreSingleBarcode(barcode.format, clean)
            }
        } ?: 0
    }

    private fun scoreSingleBarcode(format: Int, clean: String): Int {
        val formatScore = when (format) {
            Barcode.FORMAT_CODE_39 -> 200
            Barcode.FORMAT_CODE_128, Barcode.FORMAT_ITF, Barcode.FORMAT_CODABAR -> 140
            Barcode.FORMAT_DATA_MATRIX, Barcode.FORMAT_QR_CODE -> 110
            else -> 60
        }
        val lengthScore = if (clean.length in 10..16) 40 else 0
        val digitScore = clean.count { it.isDigit() } * 2
        return formatScore + lengthScore + digitScore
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
            clean to scoreSingleBarcode(barcode.format, clean)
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

    private fun recoverOcrCapTypos(rawLine: String): String {
        val line = rawLine.trim()
        if (line.length < 7) return line
        val swappedCityCapMatch = Regex(
            "^([A-Za-zÀ-ÿ'\\s.-]{2,32}?(?:\\s*\\([A-Za-z]{2}\\))?)\\s+(?:IT[-\\s]?)?([0-9]{5})(?:\\s*\\(([A-Za-z]{2})\\)|\\s+([A-Z]{2}))?$"
        ).find(line)
        if (swappedCityCapMatch != null &&
            !LIVE_STREET_RX.containsMatchIn(line) &&
            !isLogisticsPackageNoise(line) &&
            !LIVE_PHONE_RX.containsMatchIn(line)
        ) {
            val city = swappedCityCapMatch.groupValues[1].trim().trimEnd(',', '-').trim()
            val cap = swappedCityCapMatch.groupValues[2]
            val prov = swappedCityCapMatch.groupValues[3].ifBlank { swappedCityCapMatch.groupValues[4] }
            if (city.isNotBlank() && !Regex("(?i)^(?:TEL|CELL|FAX|ORDINE|ORDER|RIF|LDV|AWB|COD|COLL[OI]|PESO)$").matches(city)) {
                return buildString {
                    append(cap).append(' ').append(city)
                    if (prov.isNotBlank()) append(" (").append(prov.uppercase(Locale.ROOT)).append(')')
                }
            }
        }
        val match = Regex("^((?:IT[\\s-]+)?)([0-9OQDLISBZ]{5})((?:\\s*-\\s*|\\s+)[A-Za-zÀ-ÿ'()\\s]{2,})$").find(line)
            ?: return line
        val prefix = match.groupValues[1]
        val rawCap = match.groupValues[2]
        val tail = match.groupValues[3]
        if (rawCap.all { it.isDigit() }) return line
        if (rawCap.count { it.isDigit() } < 3) return line
        val upperTailWord = tail.trimStart('-', ' ').takeWhile { it.isLetter() }.uppercase(Locale.ROOT)
        if (upperTailWord in setOf("KG", "GR", "GRAMMI", "CM", "MM", "PZ", "PEZZI", "COLLO", "COLLI", "ORDINE", "ORDER", "EUR", "EURO")) {
            return line
        }
        val fixedCap = buildString(5) {
            rawCap.forEach { ch ->
                append(
                    when (ch) {
                        'O', 'Q', 'D' -> '0'
                        'I', 'L' -> '1'
                        'B' -> '8'
                        'S' -> '5'
                        'Z' -> '2'
                        else -> ch
                    }
                )
            }
        }
        return if (fixedCap.all { it.isDigit() }) "$prefix$fixedCap$tail" else line
    }

    private fun extractInlineDeliveryNoteFromAddressSegment(segment: String): Pair<String, String> {
        val inlineParenOrClauseRx = Regex(
            "(?i)(?:\\s*\\(\\s*((?:citofono|campanello|piano|scala|interno|int\\.?|cancello|portineria|custode|presso|c/o|orario)\\b[^)]*)\\)|\\s*(?:,|\\-|•|\\s)\\s*((?:citofono|campanello|piano|scala|interno|int\\.?|cancello|portineria|custode|presso|c/o|orario)\\b[^,•;\\n]*?))(?=\\s*(?:,|;|•|\\n|$))"
        )
        var working = segment.trim()
        val notes = mutableListOf<String>()
        var guard = 0
        while (guard < 6) {
            guard++
            val match = inlineParenOrClauseRx.find(working) ?: break
            val extracted = (match.groupValues[1].ifBlank { match.groupValues[2] })
                .trim()
                .trimEnd(')', ',', '-', ';', ' ')
            if (extracted.isNotBlank()) notes.add(extracted)
            working = (working.substring(0, match.range.first) + working.substring(match.range.last + 1))
                .replace(Regex("\\s*,\\s*,+"), ", ")
                .replace(Regex("\\s{2,}"), " ")
                .trim()
                .trim(',', '-', ';', ' ')
        }
        if (notes.isEmpty()) return segment to ""
        return if (working.length >= 4) {
            working to notes.distinct().joinToString(", ")
        } else {
            segment to ""
        }
    }

    private fun mergeAdjacentCapAndCityLines(lines: List<String>): List<String> {
        if (lines.size < 2) return lines
        val standaloneCapRx = Regex("^(?:IT[\\s-]+)?[0-9OQDLISBZ]{5}$")
        val cityOnlyRx = Regex("^(?!(?:VIA|VIALE|V1A|VLA|UIA|PIAZZA|CORSO|STRADA|VICOLO|LARGO|TEL|CELL|FAX|P\\.?\\s*IVA|MITT|DEST)\\b)[A-Za-zÀ-ÿ'][A-Za-zÀ-ÿ'\\s.-]{1,36}(?:\\s*\\([A-Za-z]{2}\\)|\\s+[A-Z]{2})?$", RegexOption.IGNORE_CASE)
        val cognomeRx = Regex("(?i)^COGNOME\\s*[:\\-]\\s*(.+)$")
        val nomeRx = Regex("(?i)^NOME\\s*[:\\-]\\s*(.+)$")
        val out = ArrayList<String>(lines.size)
        var i = 0
        while (i < lines.size) {
            val cur = lines[i]
            val cogMatch = cognomeRx.find(cur)
            if (cogMatch != null && (i + 1) < lines.size) {
                val nomMatch = nomeRx.find(lines[i + 1])
                if (nomMatch != null) {
                    val mergedName = "${nomMatch.groupValues[1].trim()} ${cogMatch.groupValues[1].trim()}".trim()
                    if (mergedName.isNotBlank()) {
                        out.add(mergedName)
                        i += 2
                        continue
                    }
                }
            }
            if (cur.isNotEmpty() && standaloneCapRx.matches(cur) && (i + 1) < lines.size) {
                val next = lines[i + 1]
                if (next.isNotEmpty() && cityOnlyRx.matches(next) && !isLogisticsPackageNoise(next)) {
                    val combined = recoverOcrCapTypos("$cur $next")
                    out.add(combined)
                    i += 2
                    continue
                }
            }
            out.add(recoverOcrCapTypos(cur))
            i++
        }
        return out
    }

    private fun extractBestTrackingCode(rawText: String, phoneRegex: Regex): String {
        val labeledRx = Regex(
            "(?i)(?:LDV|AWB|TRACKING|TRK|BARCODE|CODE\\s*39|CODICE\\s*(?:SPEDIZIONE|TRACCIATURA|INVIO)?|SPEDIZIONE)\\s*[:\\-#]?\\s*([A-Z0-9\\-\\.\\$/\\+%]{8,20})"
        )
        val labeledMatch = labeledRx.findAll(rawText.uppercase(Locale.ITALIAN))
            .map { it.groupValues[1].trim() }
            .firstOrNull { tok ->
                tok.count { it.isDigit() } >= 3 && !phoneRegex.matches(tok) && !isLogisticsPackageNoise(tok)
            }
        if (!labeledMatch.isNullOrBlank()) {
            return Code39Encoder.sanitizeCode39(labeledMatch).take(20)
        }

        val strippedForTracking = rawText.lines()
            .filterNot { ln ->
                Regex("(?i)\\b(?:TEL\\.?|CELL\\.?|TELEFONO|PHONE|FAX|P\\.?\\s*IVA|C\\.?\\s*F\\.?)\\b").containsMatchIn(ln)
            }
            .joinToString("\n")
            .replace(phoneRegex, " ")

        val upperStripped = strippedForTracking.uppercase(Locale.ITALIAN)
        val tokenRegex = Regex("[A-Z0-9\\-\\.\\$/\\+%]{9,20}")
        val compact = upperStripped.replace(" ", "")
        val candidates = (tokenRegex.findAll(upperStripped).map { it.value }.toList() +
            Regex("[A-Z0-9]{13}").findAll(compact).map { it.value }.toList())
            .map { it.trim('-', '.', '/', '+') }
            .distinct()
            .filter { tok ->
                val digits = tok.count { it.isDigit() }
                tok.length in 9..20 &&
                    digits >= 3 &&
                    !phoneRegex.matches(tok) &&
                    !isTollFreeOrServiceNumber(tok) &&
                    !isLogisticsPackageNoise(tok) &&
                    !Regex("^(?:0039|39)?3\\d{8,9}$").matches(tok)
            }

        val best = candidates.maxByOrNull { token ->
            val exact13Bonus = if (token.length == 13) 25 else 0
            val lenBonus = if (token.length in 10..16) 10 else 0
            val digitBonus = token.count { it.isDigit() }
            val alphaDigitMixBonus = if (token.any { it.isLetter() } && token.any { it.isDigit() }) 6 else 0
            exact13Bonus + lenBonus + digitBonus + alphaDigitMixBonus
        }.orEmpty()
        return Code39Encoder.sanitizeCode39(best).take(20)
    }

    fun parseTextOffline(rawText: String): LabelScanResult {
        val upperAll = rawText.uppercase(Locale.ITALIAN)

        val isRaccomandata = RACCOMANDATA_RX.containsMatchIn(upperAll)
        val parcelType = if (isRaccomandata) "RACCOMANDATA" else "PACCO"

        val phoneRegex = LIVE_PHONE_RX
        val mobilePhoneRegex = Regex("(?<!\\d)(?:\\+39|0039)?\\s*3\\d{2}[\\s\\-./]?\\d{3,4}[\\s\\-./]?\\d{3,4}(?!\\d)")

        val bestCode = extractBestTrackingCode(rawText, phoneRegex)

        val ambiguousList = mutableListOf<AmbiguousChar>()
        bestCode.forEachIndexed { idx, ch ->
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

        val streetRegex = LIVE_STREET_RX
        val capRegex = LIVE_CAP_RX
        val cityProvinceNoCapRegex = Regex(
            "^\\s*(?!(?:TEL|CELL|FAX|P\\.?\\s*IVA|MITT|DEST|COD|ORD|RIF|LDV|AWB)\\b)([A-Za-zÀ-ÿ'][A-Za-zÀ-ÿ'\\s.-]{2,32})\\s+(?:\\(([A-Za-z]{2})\\)|([A-Z]{2}))\\s*$"
        )
        val standaloneCivicRegex = Regex(
            "(?i)^\\s*(?:(?:n[°.]?|nr\\.?|num\\.?)\\s*)?(?:\\d{1,4}(?:\\s*[/-]?\\s*[A-Za-z]{1,2})?(?:\\s*(?:rosso|nero|bis|ter))?|s\\.?n\\.?c\\.?)\\s*$"
        )
        val detailKeywords = listOf(
            "CITOFONO", "CAMPANELLO", "PIANO", "SCALA", "INTERNO", "INT.",
            "CANCELLO", "PORTINERIA", "CUSTODE", "CONTRASSEGNO", "COD ", "INDICAZIONI",
            "NOTE", "LASCIARE", "CONSEGNARE", "CHIAMARE", "SUONARE",
            "PALAZZINA", "CORTILE", "PRESSO", "C/O", "ORARIO", "LOCKER", "FERMOPOSTA", "PUNTO POSTE"
        )
        val nonNameStartRegex = Regex(
            "^\\s*(?:TEL|CELL|FAX|MAIL|E-?MAIL|P\\.?\\s*IVA|C\\.?\\s*F|COD\\.?\\s*FISC|ORDINE|ORDER|FATTURA|INVOICE|DDT|LDV|AWB|RIF|SKU|LOTTO|TRACKING|SPEDIZIONE|PESO|WEIGHT|DIMENSIONI|DATA|CORRIERE|COLLO|COLLI|CITOFONO|CAMPANELLO|PIANO|SCALA|INTERNO|INT|CANCELLO|PORTINERIA|CUSTODE|CONTRASSEGNO|NOTE|INDICAZIONI|ORARIO|CONSEGNARE|LASCIARE|SUONARE|CHIAMARE|POSTE(?:\\s+ITALIANE)?|SDA(?:\\s+EXPRESS)?|BRT(?:\\s+CORRIERE)?|BARTOLINI|GLS(?:\\s+ITALY)?|DHL(?:\\s+EXPRESS)?|UPS|FEDEX|TNT|DPD|NEXIVE|INPOST|CRONO|STANDARD|EXPRESS|RICEVUTA|FIRMA|PAGATO|BARCODE|CODICE|NAZIONE|ITALIA|PROVINCIA|COMUNE|IMPORTO|TOTALE|SERVIZIO\\s+CLIENTI|ASSISTENZA|DESTINATARIO|MITTENTE)\\b",
            RegexOption.IGNORE_CASE
        )

        val inlineHeaderSplitRegex = Regex(
            "(?:\\s*\\|\\s*|\\s+)(?=(?:(?:DATI\\s+MITTENTE|RIF\\.?\\s*MITTENTE|MITTENTE|MITT\\.?|SPEDITORE|SPEDITO\\s+DA|INVIATO\\s+DA|RETURN\\s+TO|RESO\\s+A|IN\\s+CASO\\s+DI\\s+MANCATA\\s+CONSEGNA|INDIRIZZO\\s+DI\\s+CONSEGNA|PRESSO\\s+DESTINATARIO|DESTINATARIO|DESTINAZIONE|DEST\\.?|CONSEGNARE\\s+A|CONSEGNA\\s+A|SPEDIRE\\s+A|SHIP\\s+TO|DELIVER\\s+TO|RECIPIENT)(?:\\s*[:\\-]|\\s+))|(?:(?:FROM|DA|TO|A)\\s*:))",
            RegexOption.IGNORE_CASE
        )
        val senderHeaderRegex = LIVE_SENDER_HDR_RX
        val recipientHeaderRegex = LIVE_RECIPIENT_HDR_RX
        val senderCorporateHintRegex = LIVE_SENDER_CORP_RX

        fun isImplicitStreetLine(line: String): Boolean {
            val cleaned = stripTrailingAddressClutter(line, phoneRegex)
            if (cleaned.length < 5) return false
            if (capRegex.containsMatchIn(cleaned) || phoneRegex.containsMatchIn(cleaned)) return false
            if (nonNameStartRegex.containsMatchIn(cleaned) || senderCorporateHintRegex.containsMatchIn(cleaned)) return false
            if (isLogisticsPackageNoise(cleaned)) return false
            if (detailKeywords.any { k -> cleaned.contains(k, ignoreCase = true) }) return false
            val hasWords = Regex("[A-Za-zÀ-ÿ]{2,}").containsMatchIn(cleaned)
            val endsWithHouseNum = Regex(
                "(?:,|\\s)(?:(?:n[°.]?|nr\\.?)\\s*)?(?:\\d{1,4}(?:\\s*[/-]?\\s*[A-Za-z]{1,2})?|s\\.?n\\.?c\\.?)\\s*$",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(cleaned)
            return hasWords && endsWithHouseNum
        }

        val preprocessedLines = mergeAdjacentCapAndCityLines(
            rawText
                .replace(inlineHeaderSplitRegex, "\n")
                .lines()
                .map { ln ->
                    ln.trim()
                        .replace(Regex("(?i)^(?:IND(?:IRIZZO)?\\.?|CAP)\\s*[:\\-]+\\s*"), "")
                        .replace(Regex("(?i)(?:,\\s*|\\s+)(?:ITALIA|ITALY)\\s*$"), "")
                        .trim()
                }
        )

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
            if (streetRegex.containsMatchIn(line) || isImplicitStreetLine(line)) currentSection.hasStreet = true
            if (capRegex.containsMatchIn(line)) currentSection.hasCap = true
        }

        fun lookaheadHasAddressBeforeNextHeader(fromIndex: Int): Pair<Boolean, Boolean> {
            for (j in fromIndex until preprocessedLines.size) {
                val next = preprocessedLines[j]
                if (next.isEmpty()) continue
                if (senderHeaderRegex.containsMatchIn(next) || recipientHeaderRegex.containsMatchIn(next)) {
                    break
                }
                if (streetRegex.containsMatchIn(next) || isImplicitStreetLine(next)) return true to true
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

            val isStreet = streetRegex.containsMatchIn(line) || isImplicitStreetLine(line)
            val isCap = capRegex.containsMatchIn(line)
            val isPhone = phoneRegex.containsMatchIn(line) && line.count { it.isDigit() } >= 6
            val isDetail = detailKeywords.any { line.contains(it, ignoreCase = true) } &&
                !senderCorporateHintRegex.containsMatchIn(line)
            val isNoise = (bestCode.isNotBlank() && line == bestCode) || isLogisticsPackageNoise(line) ||
                (line.count { it.isLetter() } < 3 && !standaloneCivicRegex.matches(line))

            val shouldStartNewBlock = when {
                currentSection.hasCap && !currentSection.hasStreet && isStreet && !previousWasBlank &&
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

        val phoneCandidates = targetLines.flatMap { line ->
            val hasTelLabel = Regex("(?i)\\b(?:TEL|CELL|REC|DEST|CONTATTO|TELEFONO|PHONE)\\b").containsMatchIn(line)
            val isExcludedLine = Regex("(?i)\\b(?:MITTENTE|MITT|SERVIZIO\\s+CLIENTI|ASSISTENZA|NUMERO\\s+VERDE)\\b").containsMatchIn(line)
            if (isExcludedLine) {
                emptyList()
            } else {
                phoneRegex.findAll(line).mapNotNull { match ->
                    val candidate = match.value.replace(Regex("\\s+"), " ").trim()
                    val digits = candidate.filter { it.isDigit() }.removePrefix("0039").removePrefix("39")
                    if (digits.length !in 8..11 || isTollFreeOrServiceNumber(candidate) || (bestCode.isNotBlank() && digits == bestCode)) {
                        null
                    } else {
                        val isMobile = digits.startsWith("3")
                        val score = (if (isMobile) 30 else 10) + (if (hasTelLabel) 25 else 0)
                        candidate to score
                    }
                }.toList()
            }
        }
        val detectedPhone = phoneCandidates.maxByOrNull { it.second }?.first ?: ""

        val addressLines = mutableListOf<String>()
        var inlineNameCandidate = ""
        var pickedStreetLine = ""
        var pickedCapLine = ""
        var pickedCityNoCapFallback = ""
        val extractedInlineNotes = mutableListOf<String>()

        fun cleanStreetCandidate(rawStreetLine: String, lineIndex: Int): String {
            val (withoutInlineNote, notePart) = extractInlineDeliveryNoteFromAddressSegment(
                stripTrailingAddressClutter(rawStreetLine, phoneRegex)
            )
            if (notePart.isNotBlank()) extractedInlineNotes.add(notePart)
            var cleanStreetPart = withoutInlineNote
                .replace(Regex("(?i)\\b(?:v1a|vla|uia)\\b"), "Via")
                .replace(Regex("(?i)\\b(?:c5o|c\\.5o)\\b"), "Corso")
                .replace(Regex("(?i)\\b(?:p\\.z2a|p22a)\\b"), "Piazza")
                .replace(Regex("(?i)\\bv1ale\\b"), "Viale")
                .replace(Regex("(?<=\\p{L}{3})(\\d{1,4}(?:/[A-Za-z]{1,2})?)\\b"), " $1")
                .replace(Regex("\\s+"), " ")
                .trim()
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
                if (cleanPrefix.isNotBlank()) {
                    if (capRegex.containsMatchIn(cleanPrefix)) {
                        val (capAddr, capNote) = extractInlineDeliveryNoteFromAddressSegment(
                            stripTrailingAddressClutter(cleanPrefix, phoneRegex)
                        )
                        if (capNote.isNotBlank()) extractedInlineNotes.add(capNote)
                        if (capAddr.isNotBlank() && pickedCapLine.isBlank()) {
                            pickedCapLine = capAddr
                        }
                    } else if (inlineNameCandidate.isBlank() &&
                        !nonNameStartRegex.containsMatchIn(cleanPrefix) &&
                        !senderCorporateHintRegex.containsMatchIn(cleanPrefix) &&
                        !isLogisticsPackageNoise(cleanPrefix) &&
                        cleanPrefix.count { it.isLetter() } >= 4 &&
                        cleanPrefix.count { it.isDigit() } <= 2
                    ) {
                        inlineNameCandidate = cleanPrefix
                    }
                }
                val candidateStreet = cleanStreetCandidate(line.substring(streetMatch.range.first), i)
                if (candidateStreet.isNotBlank()) {
                    pickedStreetLine = candidateStreet
                }

                if (!capRegex.containsMatchIn(pickedStreetLine) && pickedCapLine.isBlank()) {
                    for (j in (i + 1) until targetLines.size) {
                        val ahead = targetLines[j]
                        if (streetRegex.containsMatchIn(ahead)) break
                        if (capRegex.containsMatchIn(ahead) && !isLogisticsPackageNoise(ahead)) {
                            val (capAddr, capNote) = extractInlineDeliveryNoteFromAddressSegment(
                                stripTrailingAddressClutter(ahead, phoneRegex)
                            )
                            if (capNote.isNotBlank()) extractedInlineNotes.add(capNote)
                            if (capAddr.isNotBlank() && pickedCapLine.isBlank()) {
                                pickedCapLine = capAddr
                            }
                            break
                        } else if (pickedCityNoCapFallback.isBlank() &&
                            cityProvinceNoCapRegex.matches(ahead) &&
                            !senderCorporateHintRegex.containsMatchIn(ahead) &&
                            !isLogisticsPackageNoise(ahead)
                        ) {
                            pickedCityNoCapFallback = ahead.trim()
                        }
                    }
                }
            } else if (pickedStreetLine.isBlank() && isImplicitStreetLine(line)) {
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
                val (capAddr, capNote) = extractInlineDeliveryNoteFromAddressSegment(
                    stripTrailingAddressClutter(line, phoneRegex)
                )
                if (capNote.isNotBlank()) extractedInlineNotes.add(capNote)
                if (capAddr.isNotBlank()) pickedCapLine = capAddr
            } else if (pickedCapLine.isBlank() &&
                pickedCityNoCapFallback.isBlank() &&
                cityProvinceNoCapRegex.matches(line) &&
                !senderCorporateHintRegex.containsMatchIn(line) &&
                !isLogisticsPackageNoise(line)
            ) {
                pickedCityNoCapFallback = line.trim()
            }
        }
        if (pickedStreetLine.isNotBlank()) addressLines.add(pickedStreetLine)
        if (pickedCapLine.isNotBlank()) {
            addressLines.add(pickedCapLine)
        } else if (pickedStreetLine.isNotBlank() && pickedCityNoCapFallback.isNotBlank()) {
            addressLines.add(pickedCityNoCapFallback)
        }
        val detectedAddress = addressLines.distinct().joinToString(", ").trim()

        val salutationPrefixRx = Regex("(?i)^(?:C\\.?\\s*A\\.?|ATTN|ATT\\.NE|GENT\\.?(?:MO|MA|LE)?|SIG\\.?(?:RA)?|NOME|CLIENTE|DESTINATARIO)\\s*[:\\-.]?\\s*")
        val recipient = targetLines.firstNotNullOfOrNull { rawLine ->
            val withoutSalutation = rawLine.replace(salutationPrefixRx, "").trim()
            val (withoutInlineNote, inlineNote) = extractInlineDeliveryNoteFromAddressSegment(withoutSalutation)
            val withoutPhone = withoutInlineNote
                .replace(Regex("(?i)\\s*[-•,|]?\\s*(?:TEL\\.?|CELL\\.?|TELEFONO|PHONE)\\s*[:\\-]?\\s*" + phoneRegex.pattern + ".*$"), "")
                .replace(phoneRegex, "")
                .trim()
                .trimEnd('-', ',', '•', ':', ' ')
                .trim()
            if (withoutPhone.isBlank()) return@firstNotNullOfOrNull null
            if (streetRegex.containsMatchIn(withoutPhone) ||
                isImplicitStreetLine(withoutPhone) ||
                standaloneCivicRegex.matches(withoutPhone) ||
                capRegex.containsMatchIn(withoutPhone) ||
                cityProvinceNoCapRegex.matches(withoutPhone) ||
                nonNameStartRegex.containsMatchIn(withoutPhone) ||
                senderCorporateHintRegex.containsMatchIn(withoutPhone) ||
                isLogisticsPackageNoise(withoutPhone) ||
                (bestCode.isNotBlank() && withoutPhone == bestCode) ||
                RACCOMANDATA_RX.containsMatchIn(withoutPhone) ||
                withoutPhone.count { it.isLetter() } < 4 ||
                withoutPhone.count { it.isDigit() } > 2
            ) {
                null
            } else {
                if (inlineNote.isNotBlank()) extractedInlineNotes.add(inlineNote)
                withoutPhone
            }
        } ?: inlineNameCandidate

        val lineDetails = targetLines.filter { l ->
            !senderCorporateHintRegex.containsMatchIn(l) &&
                detailKeywords.any { k -> l.contains(k, ignoreCase = true) } &&
                !(streetRegex.containsMatchIn(l) && !listOf("CITOFONO", "CAMPANELLO", "PIANO", "SCALA", "INTERNO", "INT.", "CANCELLO", "PORTINERIA", "CONTRASSEGNO").any { l.contains(it, ignoreCase = true) })
        }
        val rawDetails = (lineDetails + extractedInlineNotes).distinct().joinToString(" • ")

        return postSanitizeScanResult(
            LabelScanResult(
                code39 = bestCode,
                ambiguousChars = ambiguousList.take(6),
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

    private fun extractFallbackPhoneSafely(rawText: String): String {
        if (rawText.isBlank()) return ""
        val nonPhoneLineRx = Regex(
            "(?i)\\b(?:MITTENTE|MITT\\.?|SERVIZIO\\s+CLIENTI|ASSISTENZA|NUMERO\\s+VERDE|P\\.?\\s*IVA|PARTITA\\s*IVA|C\\.?\\s*F\\.?|COD\\.?\\s*FISC(?:ALE)?|FAX|ORDINE|ORDER|DDT|LDV|AWB|TRACKING|FATTURA|SKU|PESO|WEIGHT)\\b"
        )
        val filtered = rawText.split('\n', ';', '•')
            .map { it.trim() }
            .filter { it.isNotBlank() && !nonPhoneLineRx.containsMatchIn(it) }
            .joinToString("\n")
        if (filtered.isBlank()) return ""
        return LIVE_PHONE_RX.findAll(filtered)
            .mapNotNull { match -> sanitizePhoneNumber(match.value).takeIf { it.isNotBlank() } }
            .firstOrNull()
            .orEmpty()
    }

    internal fun postSanitizeScanResult(raw: LabelScanResult): LabelScanResult {
        var cleanPhone = sanitizePhoneNumber(raw.phoneNumber)
        var cleanAddress = sanitizeExtractedAddress(raw.address)
        var cleanRecipient = ""
        val extraDetails = mutableListOf<String>()

        if (cleanPhone.isBlank() && raw.address.isNotBlank()) {
            cleanPhone = extractFallbackPhoneSafely(raw.address)
        }
        if (cleanPhone.isBlank() && raw.recipientName.isNotBlank()) {
            cleanPhone = extractFallbackPhoneSafely(raw.recipientName)
        }

        if (cleanAddress.isBlank() && raw.recipientName.isNotBlank() &&
            (LIVE_STREET_RX.containsMatchIn(raw.recipientName) || LIVE_CAP_RX.containsMatchIn(raw.recipientName))
        ) {
            val segments = raw.recipientName
                .replace(Regex("(?i)\\s*[-•,|]?\\s*(?:TEL\\.?|CELL\\.?|TELEFONO|PHONE)\\s*[:\\-]?\\s*" + LIVE_PHONE_RX.pattern + ".*$"), "")
                .split(Regex("\\s*[-–—|;]\\s+|\\n+"))
                .map { it.trim() }
                .filter { it.isNotBlank() }
            val addrParts = mutableListOf<String>()
            val recParts = mutableListOf<String>()
            for (seg in segments) {
                val (segClean, segNote) = extractInlineDeliveryNoteFromAddressSegment(seg)
                if (segNote.isNotBlank()) extraDetails.add(segNote)
                if (LIVE_STREET_RX.containsMatchIn(segClean) || LIVE_CAP_RX.containsMatchIn(segClean)) {
                    addrParts.add(segClean)
                } else {
                    recParts.add(segClean)
                }
            }
            if (addrParts.isNotEmpty()) {
                cleanAddress = sanitizeExtractedAddress(addrParts.joinToString(", "))
            }
            if (recParts.isNotEmpty()) {
                cleanRecipient = sanitizeRecipientName(recParts.joinToString(" "))
            }
        } else {
            cleanRecipient = sanitizeRecipientName(raw.recipientName)
        }

        if (cleanAddress.isNotBlank()) {
            val (addrClean, addrNote) = extractInlineDeliveryNoteFromAddressSegment(cleanAddress)
            cleanAddress = addrClean
            if (addrNote.isNotBlank()) extraDetails.add(addrNote)
        }
        if (cleanAddress.isBlank() && cleanRecipient.isNotBlank() &&
            (LIVE_STREET_RX.containsMatchIn(cleanRecipient) || LIVE_CAP_RX.containsMatchIn(cleanRecipient))
        ) {
            cleanAddress = sanitizeExtractedAddress(cleanRecipient)
            cleanRecipient = ""
        }
        if (cleanRecipient.equals(cleanAddress, ignoreCase = true)) {
            cleanRecipient = ""
        }
        if (cleanPhone.isBlank() && raw.phoneNumber.isBlank() && raw.details.isNotBlank()) {
            cleanPhone = extractFallbackPhoneSafely(raw.details)
        }

        val combinedDetails = listOf(raw.details, extraDetails.joinToString(" • "))
            .filter { it.isNotBlank() }
            .joinToString(" • ")
        val cleanDetails = sanitizeDeliveryDetails(combinedDetails)
        return raw.copy(
            code39 = Code39Encoder.sanitizeCode39(raw.code39).take(20),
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
        val phonePattern = LIVE_PHONE_RX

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
            .replace(
                Regex(
                    "(?i)^\\s*(?:(?:DESTINATARIO|DEST\\.?|RECIPIENT|CONSEGNARE\\s+A|SPEDIRE\\s+A|SHIP\\s+TO|DELIVER\\s+TO|C\\.?\\s*A\\.?|ATTN|ATT\\.NE|GENT\\.?(?:MO|MA|LE)?|SIG\\.?(?:RA)?|NOME|CLIENTE)\\s*(?:[:\\-]+\\s*|\\s+)|(?:A|TO)\\s*[:\\-]+\\s*)"
                ),
                ""
            )
            .replace(Regex("(?i)\\s*[-•,|]?\\s*(?:TEL\\.?|CELL\\.?|TELEFONO|PHONE)\\s*[:\\-]?\\s*" + LIVE_PHONE_RX.pattern + ".*$"), "")
            .replace(LIVE_PHONE_RX, "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimEnd('-', ',', '•', ':', ' ')
            .trim()
        if (cleaned.isBlank()) return ""
        if (Regex("(?i)^\\s*(?:MITTENTE|MITT\\.?|FROM|DA|SPEDITORE|RETURN|RESO|P\\.?\\s*IVA|C\\.?\\s*F|ORDINE|ORDER|FATTURA|DDT|LDV|AWB|TRACKING|PESO|WEIGHT|HUB|DEPOSITO|FILIALE|POSTE(?:\\s+ITALIANE)?|BRT|GLS|SDA|DHL|UPS|FEDEX|TNT|DPD|NEXIVE)\\b").containsMatchIn(cleaned)) {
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
        if (Regex("(?i)\\b(?:MITTENTE|MITT\\.?|SERVIZIO\\s+CLIENTI|ASSISTENZA|NUMERO\\s+VERDE|P\\.?\\s*IVA|PARTITA\\s*IVA|C\\.?\\s*F\\.?|COD\\.?\\s*FISC(?:ALE)?|FAX|ORDINE|ORDER|DDT|LDV|AWB|TRACKING|FATTURA|SKU|PESO|WEIGHT)\\b").containsMatchIn(raw)) {
            return ""
        }
        if (isTollFreeOrServiceNumber(raw)) return ""
        val match = LIVE_PHONE_RX.find(raw)?.value?.replace(Regex("\\s+"), " ")?.trim() ?: return ""
        val digits = match.filter { it.isDigit() }.removePrefix("0039").removePrefix("39")
        if (digits.length !in 8..11) return ""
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
            .replace(Regex("(?i)\\s*[-•,|]?\\s*(?:TEL\\.?|CELL\\.?|TELEFONO|PHONE)\\s*[:\\-]?\\s*" + phoneRegex.pattern + ".*$"), "")
            .replace(Regex("(?i)\\s*[-•,|]?\\s*(?:P\\.?\\s*IVA|C\\.?\\s*F\\.?|COD\\.?\\s*FISC\\.?|ORDINE|ORDER|FATTURA|INVOICE|DDT|LDV|AWB|RIF\\.?|SKU|PESO|WEIGHT|COLL[OI]|BAY|BAIA|LINEA|HUB)\\s*[:\\-#]?\\s*[A-Z0-9._\\-/]+.*$"), "")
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

    private fun isCoordinateSaneForContext(
        lat: Double,
        lng: Double,
        nearLat: Double?,
        nearLng: Double?
    ): Boolean {
        if (!lat.isFinite() || !lng.isFinite()) return false
        if (RoadRoutingEngine.isPlausibleItalyCoordinate(lat, lng)) return true
        return nearLat != null && nearLng != null && haversineKm(lat, lng, nearLat, nearLng) <= 250.0
    }

    /**
     * Token-free progressive hierarchical geocoder:
     * 1. Persistent disk & in-memory LRU cache.
     * 2. Android native Geocoder across progressive Italian query variants (0 AI tokens).
     * 3. Concurrent Photon OSM + rate-limited Nominatim OSM across progressive queries (0 AI tokens).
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

        val progressiveQueries = RoadRoutingEngine.buildItalianGeocodeQueries(address)
        if (progressiveQueries.isEmpty()) return null

        suspend fun queryNativeGeocoder(q: String): Pair<Double, Double>? {
            if (!Geocoder.isPresent()) return null
            val geocoder = Geocoder(context, Locale.ITALY)
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                withTimeout(3_500L) {
                    suspendCancellableCoroutine { cont ->
                        try {
                            geocoder.getFromLocationName(q, 3) { results ->
                                val hit = results.firstOrNull { isCoordinateSaneForContext(it.latitude, it.longitude, nearLat, nearLng) }
                                if (cont.isActive) cont.resume(hit?.let { it.latitude to it.longitude })
                            }
                        } catch (_: Exception) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
            } else {
                withTimeout(3_500L) {
                    withContext(Dispatchers.IO) {
                        val list = geocoder.getFromLocationName(q, 3).orEmpty()
                        list.firstOrNull { isCoordinateSaneForContext(it.latitude, it.longitude, nearLat, nearLng) }
                            ?.let { it.latitude to it.longitude }
                    }
                }
            }
        }

        // Try native Geocoder on top 2 progressive variants (exact normalized, and civic/CAP relaxed)
        val nativeCandidatesToTry = if (progressiveQueries.size >= 3) {
            listOf(progressiveQueries[0], progressiveQueries[2])
        } else {
            progressiveQueries.take(2)
        }
        for (q in nativeCandidatesToTry) {
            val nativeResult = try {
                queryNativeGeocoder(q)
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
        }

        // Photon OSM (fast, no 1req/s limit) across progressive queries
        val photonResult = try {
            withTimeout(4_500L) {
                RoadRoutingEngine.searchPhotonCandidates(address, nearLat, nearLng, limit = 3)
                    .firstOrNull { isCoordinateSaneForContext(it.latitude, it.longitude, nearLat, nearLng) }
                    ?.let { it.latitude to it.longitude }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (photonResult != null) {
            geocodeCache.put(normalizedKey, photonResult)
            saveGeocodeToDisk(context, normalizedKey, photonResult)
            return photonResult
        }

        // Rate-limited Nominatim OSM across progressive queries
        val nominatimResult = try {
            withTimeout(7_000L) {
                RoadRoutingEngine.searchNominatimCandidates(address, nearLat, nearLng, limit = 3)
                    .firstOrNull { isCoordinateSaneForContext(it.latitude, it.longitude, nearLat, nearLng) }
                    ?.let { it.latitude to it.longitude }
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
     * 3. Photon OSM + Nominatim structured candidates.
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
            val photonHits = try {
                withTimeout(4_000L) {
                    RoadRoutingEngine.searchPhotonCandidates(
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
            photonHits.forEach(::addUnique)
        }

        if (out.size < limit) {
            val nominatimHits = try {
                withTimeout(5_000L) {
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
        private val CONTROL_CHARS_RX = Regex("[\\p{Cntrl}\\uFFFD]+")
        private val MULTI_SPACE_RX = Regex("\\s{2,}")
        private val RACCOMANDATA_RX = Regex(
            "(?i)(?:\\bRACCOMANDAT[AO]\\b|\\bRACCOMAND\\.?|\\bRACC\\.(?:\\s|$)|\\bATTI?\\s+GIUDIZIARI[OA]?\\b|\\bAVVISO\\s+DI\\s+RICEVIMENTO\\b|\\bPOSTA\\s*[14]\\b|(?<!\\p{L})A\\s*[./]\\s*R\\.?(?!\\p{L})|\\bA\\.?\\s*G\\.?(?=[\\s:\\-\\d]|$))"
        )
        private val LIVE_PHONE_RX = Regex(
            "(?<!\\d)(?:\\+39|0039)?\\s*(?:\\(\\s*0\\d{1,3}\\s*\\)|3\\d{2}|0\\d{1,3})[\\s\\-./]?(?:\\d{2}[\\s\\-./]?\\d{2}[\\s\\-./]?\\d{2,4}|\\d{3,4}[\\s\\-./]?\\d{3,4})(?!\\d)"
        )
        private val LIVE_STREET_RX = Regex(
            "(?i)(?:\\b(?:via|viale|v1ale|v1a|vla|uia|piazza|p\\.z2a|p22a|piazzetta|piazzale|corso|c5o|c\\.5o|strada|vicolo|vico|largo|lungomare|lungotevere|lungarno|lungop[oò]|lungadige|lungodora|circonvallazione|bastioni|spalto|calata|riva|salita|discesa|scalita|traversa|localita|località|frazione|borgata|borgo|contrada|regione|rione|rotonda|rotatoria|raccordo|galleria|corte|cascina|podere|masseria|villaggio|quartiere|parco|residence|calle|fondamenta|campiello|campo|ramo|porta|ronco|passeggiata|zona\\s+ind(?:ustriale)?|area\\s+pip|nucleo\\s+ind(?:ustriale)?)|(?:^|\\s)(?:v\\.le|v\\.lo|vle|vlo|p\\.zza|p\\.za|p\\.le|p\\.tta|ptta|pza|pzza|c\\.so|c/so|cso|l\\.go|lgo|circ\\.ne|c\\.ne|str\\.|vic\\.|trav\\.|loc\\.|fraz\\.|c\\.da|cda|reg\\.|borg\\.|casc\\.|q\\.re|pass\\.|z\\.i\\.|p\\.i\\.p\\.|s\\.s\\.|s\\.p\\.|s\\.r\\.|s\\.c\\.|ss\\s?\\d+|sp\\s?\\d+|sr\\s?\\d+)(?:\\s|\\b|$)|(?:^|[:\\-,]\\s*)v[./]\\s*[A-Za-zÀ-ÿ]).*"
        )
        private val LIVE_CAP_RX = Regex(
            "(?:IT[-\\s]?)?\\b\\d{5}(?:\\s*-\\s*|\\s+)(?!(?:KG|GR|GRAMMI|CM|MM|PZ|PEZZI|COLL[OI]|ORDINE|ORDER|RIF|LDV|AWB|EUR|EURO)\\b)[A-Za-zÀ-ÿ'\\s()]{2,}"
        )
        private val LIVE_SENDER_HDR_RX = Regex(
            "^\\s*(?:(?:DATI\\s+MITTENTE|RIF\\.?\\s*MITTENTE|MITTENTE|MITT\\.?|SPEDITORE|SPEDITO\\s+DA|INVIATO\\s+DA|ORDINE\\s+DA|RETURN\\s+TO|RESO\\s+A|RESTITUIRE\\s+A|IN\\s+CASO\\s+DI\\s+MANCATA\\s+CONSEGNA|SE\\s+NON\\s+RECAPITATO|SENDER|SHIPPER)(?:\\s*[:\\-]|\\s+|$)|(?:FROM|DA|RESO)(?:\\s*[:\\-]|\\s*$))",
            RegexOption.IGNORE_CASE
        )
        private val LIVE_SENDER_CORP_RX = Regex(
            "(?i)\\b(s\\.r\\.l\\.?|srl|s\\.p\\.a\\.?|spa|s\\.a\\.s\\.?|snc|logistic|logistica|magazzino|filiale|deposito|piattaforma|smistamento|warehouse|fulfillment|amazon|zalando|vinted|ebay|temu|shein|p\\.?\\s*iva|servizio\\s+clienti|assistenza|sede\\s+legale|res[oi]|return|hub)\\b"
        )
        private val LIVE_RECIPIENT_HDR_RX = Regex(
            "^\\s*(?:(?:INDIRIZZO\\s+DI\\s+CONSEGNA|PRESSO\\s+DESTINATARIO|DESTINATARIO|DESTINAZIONE|DEST\\.?|CONSEGNARE\\s+A|CONSEGNA\\s+A|SPEDIRE\\s+A|SHIP\\s+TO|DELIVER\\s+TO|RECIPIENT)(?:\\s*[:\\-]|\\s+|$)|(?:CONSEGNA|DEST|A|TO)\\s*:(?:\\s+|$))",
            RegexOption.IGNORE_CASE
        )
        private val LIVE_TRACKING_TOKEN_RX = Regex("""[A-Z0-9\-\.\$/\+%]{9,18}""")
        private val LIVE_DEST_PREFIX_RX = Regex(
            "(?i)^\\s*(?:DESTINATARIO|DEST\\.?|CONSEGNA\\s+A|SHIP\\s+TO|TO|A)\\s*[:\\-]\\s*"
        )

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
