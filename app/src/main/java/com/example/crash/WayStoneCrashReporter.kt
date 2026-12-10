package com.example.crash

import android.content.ActivityNotFoundException
import android.content.Context
import android.database.sqlite.SQLiteException
import android.util.Log
import android.view.WindowManager
import org.json.JSONException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLException

data class CrashReport(
    val timestampMs: Long,
    val threadName: String,
    val exceptionClass: String,
    val exceptionMessage: String,
    val userExplanation: String,
    val technicalDetails: String,
    val lastScreen: String,
    val lastAction: String
) {
    fun formattedTimestamp(): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.ITALY).format(Date(timestampMs))

    fun toShareableText(): String = buildString {
        appendLine("WayStone39 — Rapporto chiusura inaspettata")
        appendLine("Data/Ora: ${formattedTimestamp()}")
        if (lastScreen.isNotBlank()) appendLine("Schermata: $lastScreen")
        if (lastAction.isNotBlank()) appendLine("Ultima operazione: $lastAction")
        appendLine("Diagnosi: $userExplanation")
        appendLine("Eccezione: $exceptionClass: $exceptionMessage")
        if (threadName.isNotBlank()) appendLine("Thread: $threadName")
        if (technicalDetails.isNotBlank()) {
            appendLine("--- Dettagli tecnici ---")
            appendLine(technicalDetails)
        }
    }.trim()
}

/**
 * Installs a process-wide uncaught exception handler that synchronously persists
 * a user-friendly Italian diagnosis plus compact stack context before the app exits.
 * On the next cold launch, MainActivity reads and displays the report once.
 */
object WayStoneCrashReporter {
    private const val TAG = "WayStoneCrashReporter"
    private const val PREFS_NAME = "waystone39_crash_reporter"
    private const val KEY_HAS_CRASH = "has_pending_crash"
    private const val KEY_TIMESTAMP = "crash_timestamp_ms"
    private const val KEY_THREAD = "crash_thread"
    private const val KEY_EX_CLASS = "crash_ex_class"
    private const val KEY_EX_MESSAGE = "crash_ex_message"
    private const val KEY_EXPLANATION = "crash_user_explanation"
    private const val KEY_TECHNICAL = "crash_technical"
    private const val KEY_LAST_SCREEN = "crash_last_screen"
    private const val KEY_LAST_ACTION = "crash_last_action"

    private val handlingCrash = AtomicBoolean(false)

    @Volatile
    private var previousDefaultHandler: Thread.UncaughtExceptionHandler? = null

    @Volatile
    private var activeHandler: WayStoneUncaughtHandler? = null

    @Volatile
    private var lastScreenBreadcrumb: String = "AVVIO"

    @Volatile
    private var lastActionBreadcrumb: String = "Inizializzazione app"

    fun install(context: Context) {
        val appContext = context.applicationContext
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current is WayStoneUncaughtHandler) {
            current.updateContext(appContext)
            return
        }
        previousDefaultHandler = current
        val handler = WayStoneUncaughtHandler(appContext)
        activeHandler = handler
        Thread.setDefaultUncaughtExceptionHandler(handler)
    }

    fun recordScreen(screenName: String) {
        if (screenName.isNotBlank()) {
            lastScreenBreadcrumb = screenName.trim().take(64)
        }
    }

    fun recordAction(action: String) {
        if (action.isNotBlank()) {
            lastActionBreadcrumb = action.trim().take(120)
        }
    }

    fun peekPendingCrash(context: Context): CrashReport? {
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(KEY_HAS_CRASH, false)) return null
            val timestamp = prefs.getLong(KEY_TIMESTAMP, 0L)
            val exClass = prefs.getString(KEY_EX_CLASS, "").orEmpty()
            val exMsg = prefs.getString(KEY_EX_MESSAGE, "").orEmpty()
            val explanation = prefs.getString(KEY_EXPLANATION, "").orEmpty()
            if (explanation.isBlank() && exClass.isBlank()) {
                clearPendingCrash(context)
                return null
            }
            CrashReport(
                timestampMs = if (timestamp > 0L) timestamp else System.currentTimeMillis(),
                threadName = prefs.getString(KEY_THREAD, "").orEmpty(),
                exceptionClass = exClass,
                exceptionMessage = exMsg,
                userExplanation = explanation.ifBlank {
                    "L'applicazione si è chiusa in modo inaspettato ($exClass)."
                },
                technicalDetails = prefs.getString(KEY_TECHNICAL, "").orEmpty(),
                lastScreen = prefs.getString(KEY_LAST_SCREEN, "").orEmpty(),
                lastAction = prefs.getString(KEY_LAST_ACTION, "").orEmpty()
            )
        } catch (e: Throwable) {
            Log.e(TAG, "Failed reading pending crash report", e)
            null
        }
    }

    fun clearPendingCrash(context: Context) {
        try {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
        } catch (e: Throwable) {
            Log.e(TAG, "Failed clearing pending crash report", e)
        }
    }

    fun recordCrashSync(
        context: Context,
        throwable: Throwable,
        threadName: String = Thread.currentThread().name
    ): CrashReport {
        val screen = lastScreenBreadcrumb
        val action = lastActionBreadcrumb
        val root = rootCauseOf(throwable)
        val exClass = root::class.java.simpleName.ifBlank { root::class.java.name }
        val exMsg = root.localizedMessage?.trim().orEmpty().take(300)
        val explanation = buildUserExplanation(throwable, screen, action)
        val technical = formatCompactStackTrace(throwable)
        val now = System.currentTimeMillis()

        val report = CrashReport(
            timestampMs = now,
            threadName = threadName,
            exceptionClass = exClass,
            exceptionMessage = exMsg,
            userExplanation = explanation,
            technicalDetails = technical,
            lastScreen = screen,
            lastAction = action
        )

        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HAS_CRASH, true)
            .putLong(KEY_TIMESTAMP, now)
            .putString(KEY_THREAD, threadName.take(64))
            .putString(KEY_EX_CLASS, exClass.take(120))
            .putString(KEY_EX_MESSAGE, exMsg)
            .putString(KEY_EXPLANATION, explanation)
            .putString(KEY_TECHNICAL, technical)
            .putString(KEY_LAST_SCREEN, screen)
            .putString(KEY_LAST_ACTION, action)
            .commit()

        return report
    }

    fun buildUserExplanation(
        throwable: Throwable,
        lastScreen: String = lastScreenBreadcrumb,
        lastAction: String = lastActionBreadcrumb
    ): String {
        val causes = generateSequence(throwable) { it.cause }.take(10).toList()
        val traceBlob = causes.joinToString("\n") {
            "${it::class.java.name}: ${it.message.orEmpty()}"
        }.lowercase(Locale.ROOT)
        val stackBlob = causes.flatMap { it.stackTrace.take(8).toList() }
            .joinToString("\n") { "${it.className}.${it.methodName}" }
            .lowercase(Locale.ROOT)

        val wherePart = buildString {
            val screenIt = translateScreenName(lastScreen)
            if (screenIt.isNotBlank()) append("nella sezione $screenIt")
            if (lastAction.isNotBlank() && lastAction != "Inizializzazione app") {
                if (isNotEmpty()) append(" ")
                append("durante '$lastAction'")
            }
        }
        val locationClause = if (wherePart.isNotBlank()) " $wherePart" else ""

        return when {
            causes.any { it is OutOfMemoryError } || "outofmemory" in traceBlob ->
                "Memoria esaurita$locationClause: l'elaborazione di immagini o tessere mappa ad alta risoluzione ha superato la RAM disponibile sul dispositivo. Prova a scansionare meno foto per volta."

            causes.any { it is SecurityException } ->
                "Permesso mancante o revocato dal sistema$locationClause. Controlla i permessi dell'app nelle Impostazioni Android (Fotocamera, Posizione, Microfono o Finestra flottante)."

            causes.any { it is SQLiteException } ||
                "corruptionexception" in traceBlob ||
                "datastore" in stackBlob ||
                "room" in stackBlob ->
                "Errore nell'archivio locale$locationClause: i dati o le preferenze salvate risultavano incoerenti durante un'operazione su disco. All'avvio l'app ripristina automaticamente le impostazioni di sicurezza."

            causes.any { it is WindowManager.BadTokenException || it is WindowManager.InvalidDisplayException } ||
                "overlay" in stackBlob ->
                "Impossibile mostrare una finestra o il widget flottante$locationClause perché la schermata precedente era già stata chiusa dal sistema."

            "camerax" in stackBlob ||
                "mlkit" in stackBlob ||
                "imageproxy" in traceBlob ||
                "camera" in traceBlob ->
                "Errore temporaneo della fotocamera o del lettore codici$locationClause. Verifica che nessun'altra app stia usando la fotocamera e riprova."

            causes.any { it is ActivityNotFoundException } ->
                "Nessuna app compatibile trovata sul dispositivo$locationClause per completare l'azione esterna richiesta."

            causes.any { it is UnknownHostException || it is SocketTimeoutException || it is SSLException || it is IOException } ->
                "Connessione di rete interrotta o file non accessibile$locationClause. Se hai poco segnale, prova ad attivare la modalità Offline dal menu."

            causes.any { it is JSONException } ->
                "Dati non validi o incompleti ricevuti da un file esterno o dal server$locationClause."

            causes.any { it is IllegalStateException || it is IllegalArgumentException || it is IndexOutOfBoundsException } -> {
                val detail = rootCauseOf(throwable).localizedMessage?.trim().orEmpty()
                    .takeIf { it.isNotBlank() && it.length <= 140 }
                if (detail != null) {
                    "Si è verificato uno stato imprevisto$locationClause ($detail)."
                } else {
                    "Si è verificato un errore interno di elaborazione$locationClause. L'operazione è stata interrotta per proteggere i tuoi dati."
                }
            }

            else -> {
                val root = rootCauseOf(throwable)
                val simpleName = root::class.java.simpleName.ifBlank { "Errore" }
                val detail = root.localizedMessage?.trim().orEmpty().take(120)
                if (detail.isNotBlank()) {
                    "Chiusura inaspettata$locationClause ($simpleName: $detail)."
                } else {
                    "Chiusura inaspettata$locationClause ($simpleName). Tutti i dati salvati in locale sono stati preservati."
                }
            }
        }
    }

    private fun translateScreenName(raw: String): String = when (raw.uppercase(Locale.ROOT)) {
        "ROUTE" -> "Giro"
        "SCANNER" -> "Scansione"
        "CODES" -> "Codici"
        "ICY_ROADS" -> "Strade bloccate"
        "HISTORY" -> "Storico"
        "PHONEBOOK" -> "Rubrica"
        "LOGIN" -> "Accesso Google"
        "API_SETUP" -> "Configurazione API"
        "AVVIO" -> "Avvio"
        else -> raw
    }

    private fun rootCauseOf(throwable: Throwable): Throwable {
        var cur = throwable
        var depth = 0
        while (depth < 12) {
            val next = cur.cause ?: break
            if (next === cur) break
            cur = next
            depth++
        }
        return cur
    }

    private fun formatCompactStackTrace(throwable: Throwable): String {
        val sb = StringBuilder()
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 3) {
            if (depth > 0) sb.append("Caused by: ")
            sb.append(current::class.java.name)
            val msg = current.message
            if (!msg.isNullOrBlank()) {
                sb.append(": ").append(msg.take(200))
            }
            sb.append('\n')
            current.stackTrace.take(8).forEach { frame ->
                sb.append("  at ").append(frame.className).append('.').append(frame.methodName)
                    .append('(').append(frame.fileName ?: "?").append(':').append(frame.lineNumber).append(")\n")
            }
            current = if (current.cause === current) null else current.cause
            depth++
        }
        return sb.toString().trim().take(2000)
    }

    fun resetForTest(context: Context) {
        clearPendingCrash(context)
        lastScreenBreadcrumb = "AVVIO"
        lastActionBreadcrumb = "Inizializzazione app"
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current is WayStoneUncaughtHandler) {
            Thread.setDefaultUncaughtExceptionHandler(previousDefaultHandler)
        }
        activeHandler = null
    }

    private class WayStoneUncaughtHandler(
        @Volatile private var appContext: Context
    ) : Thread.UncaughtExceptionHandler {
        fun updateContext(context: Context) {
            appContext = context.applicationContext
        }

        override fun uncaughtException(thread: Thread, throwable: Throwable) {
            if (handlingCrash.compareAndSet(false, true)) {
                try {
                    Log.e(TAG, "Uncaught exception captured on thread ${thread.name}", throwable)
                    recordCrashSync(appContext, throwable, thread.name)
                } catch (e: Throwable) {
                    Log.e(TAG, "Unable to persist crash report", e)
                } finally {
                    handlingCrash.set(false)
                }
            }
            previousDefaultHandler?.uncaughtException(thread, throwable)
        }
    }
}
