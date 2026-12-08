package com.example.navigation

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

internal object MapsExitConfirmMatcher {

    private val promptExactPhrases = listOf(
        "uscire dalla navigazione",
        "esci dalla navigazione",
        "interrompere la navigazione",
        "terminare la navigazione",
        "fine della navigazione",
        "nuova navigazione",
        "nuovo percorso",
        "cambiare destinazione",
        "cambiare percorso",
        "sostituire il percorso",
        "annullare il percorso attuale",
        "exit navigation",
        "stop navigation",
        "end navigation",
        "quit navigation",
        "leave navigation",
        "new navigation",
        "switch route",
        "replace route",
        "change destination"
    )

    private val navigationWordHints = listOf(
        "navigazione",
        "percorso",
        "navigation",
        "route"
    )

    private val confirmQuestionHints = listOf(
        "sicuro",
        "uscire",
        "interromp",
        "termin",
        "sostitu",
        "cambi",
        "are you sure",
        "exit",
        "stop",
        "end",
        "replace",
        "switch"
    )

    private val negativeLabels = setOf(
        "no",
        "non",
        "annulla",
        "cancel",
        "resta",
        "stay",
        "dismiss",
        "chiudi",
        "close",
        "indietro",
        "back",
        "riprendi",
        "resume"
    )

    private val positiveExactLabels = setOf(
        "sì",
        "si",
        "esci",
        "ok",
        "conferma",
        "continua",
        "avvia",
        "termina",
        "fine",
        "yes",
        "exit",
        "confirm",
        "continue",
        "start",
        "stop",
        "end"
    )

    fun isExitNavigationPromptText(windowTexts: List<String>): Boolean {
        if (windowTexts.isEmpty()) return false
        val combined = windowTexts
            .asSequence()
            .map { it.lowercase(Locale.ITALIAN).replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (combined.isBlank()) return false

        if (promptExactPhrases.any { it in combined }) return true

        val hasNavContext = navigationWordHints.any { it in combined }
        val hasQuestionContext = confirmQuestionHints.any { it in combined }
        return hasNavContext && hasQuestionContext
    }

    fun isPositiveConfirmButtonText(rawLabel: String): Boolean {
        val norm = rawLabel
            .lowercase(Locale.ITALIAN)
            .replace(Regex("[.!?:,;\"'()]+$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (norm.isBlank()) return false
        if (norm in negativeLabels) return false
        if (norm in positiveExactLabels) return true
        return norm.startsWith("esci ") ||
            norm.startsWith("exit ") ||
            norm.startsWith("sì,") ||
            norm.startsWith("si,") ||
            norm.startsWith("yes,")
    }
}

class MapsExitConfirmAccessibilityService : AccessibilityService() {

    private var lastClickTimestampMs: Long = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (pkg != null && pkg != MAPS_PACKAGE) return
        val now = System.currentTimeMillis()
        if (!WayStoneOverlayCoordinator.isAutoConfirmSwitchArmed(now)) return
        if (now - lastClickTimestampMs < CLICK_DEBOUNCE_MS) return

        val candidateRoots = collectCandidateMapsRoots()
        for (root in candidateRoots) {
            if (tryConfirmInWindow(root, now)) {
                WayStoneOverlayCoordinator.consumeAutoConfirmSwitch()
                lastClickTimestampMs = now
                break
            }
        }
    }

    override fun onInterrupt() {
        // No persistent state to clean up
    }

    private fun collectCandidateMapsRoots(): List<AccessibilityNodeInfo> {
        val roots = mutableListOf<AccessibilityNodeInfo>()
        try {
            windows?.forEach { window ->
                val r = window.root
                if (r != null && r.packageName?.toString() == MAPS_PACKAGE) {
                    roots.add(r)
                }
            }
        } catch (_: Exception) {
        }
        try {
            val active = rootInActiveWindow
            if (active != null && active.packageName?.toString() == MAPS_PACKAGE && roots.none { it == active }) {
                roots.add(active)
            }
        } catch (_: Exception) {
        }
        return roots
    }

    private fun tryConfirmInWindow(root: AccessibilityNodeInfo, nowMs: Long): Boolean {
        if (!WayStoneOverlayCoordinator.isAutoConfirmSwitchArmed(nowMs)) return false

        val nodes = ArrayList<AccessibilityNodeInfo>(64)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)

        while (queue.isNotEmpty() && nodes.size < MAX_INSPECTED_NODES) {
            val current = queue.removeFirst()
            nodes.add(current)
            val count = current.childCount
            for (i in 0 until count) {
                current.getChild(i)?.let { queue.addLast(it) }
            }
        }

        val allTexts = nodes.mapNotNull { node ->
            val t = node.text?.toString()?.trim().orEmpty()
            val cd = node.contentDescription?.toString()?.trim().orEmpty()
            (t.ifBlank { cd }).takeIf { it.isNotBlank() }
        }
        if (!MapsExitConfirmMatcher.isExitNavigationPromptText(allTexts)) {
            return false
        }

        val textMatchedButton = nodes.firstOrNull { node ->
            val label = node.text?.toString()?.trim().orEmpty()
                .ifBlank { node.contentDescription?.toString()?.trim().orEmpty() }
            MapsExitConfirmMatcher.isPositiveConfirmButtonText(label) &&
                findClickableAncestor(node)?.isEnabled == true
        }?.let { findClickableAncestor(it) }

        val targetButton = textMatchedButton ?: nodes.firstOrNull { node ->
            node.viewIdResourceName == "android:id/button1" &&
                node.isEnabled &&
                findClickableAncestor(node) != null
        }?.let { findClickableAncestor(it) }

        return targetButton?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun findClickableAncestor(start: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var cur = start
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable && cur.isEnabled) return cur
            cur = cur.parent
            depth++
        }
        return null
    }

    companion object {
        const val MAPS_PACKAGE = "com.google.android.apps.maps"
        private const val CLICK_DEBOUNCE_MS = 650L
        private const val MAX_INSPECTED_NODES = 180
    }
}
