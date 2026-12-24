package com.rewardautomator.reward_automator

import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

enum class AppKind(val label: String, val shortCode: String) {
    TIKTOK("TikTok", "T"),
    PINE_DRAMA("Pine Drama", "P"),
    UNKNOWN("Lainnya", "?"),
}

data class LogEntry(
    val timestamp: String,
    val level: String,
    val message: String,
) {
    fun toMap(): Map<String, String> = mapOf(
        "timestamp" to timestamp,
        "level" to level,
        "message" to message,
    )
}

object AutomationBus {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val logs = ArrayDeque<LogEntry>(100)

    @Volatile var config: AutomationConfig = AutomationConfig()
    @Volatile var isRunning: Boolean = false
    @Volatile var isPaused: Boolean = false
    @Volatile var pauseReason: String? = null
    @Volatile var serviceConnected: Boolean = false
    @Volatile var overlayVisible: Boolean = false

    @Volatile var searchCount: Int = 0
    @Volatile var tiktokAdsClosed: Int = 0
    @Volatile var pineAdsClosed: Int = 0
    @Volatile var midAdsSkipped: Int = 0

    @Volatile var tiktokStatus: String = "Menunggu..."
    @Volatile var pineStatus: String = "Menunggu..."
    @Volatile var searchStatus: String = "Siap"

    @Volatile var eventEmitter: ((Map<String, Any?>) -> Unit)? = null
    @Volatile var overlayUpdater: (() -> Unit)? = null
    @Volatile var onStateChangedCallback: (() -> Unit)? = null

    fun snapshot(): Map<String, Any?> {
        val recentLogs = synchronized(logs) { logs.map { it.toMap() } }
        return mapOf(
            "isRunning" to isRunning,
            "isPaused" to isPaused,
            "pauseReason" to (pauseReason ?: ""),
            "serviceConnected" to serviceConnected,
            "overlayVisible" to overlayVisible,
            "mode" to config.mode.wireName,
            "searchCount" to searchCount,
            "searchTarget" to config.searchTargetCount,
            "tiktokAdsClosed" to tiktokAdsClosed,
            "pineAdsClosed" to pineAdsClosed,
            "midAdsSkipped" to midAdsSkipped,
            "tiktokStatus" to tiktokStatus,
            "pineStatus" to pineStatus,
            "searchStatus" to searchStatus,
            "logs" to recentLogs,
        )
    }

    fun emitState() {
        mainHandler.post {
            overlayUpdater?.invoke()
            onStateChangedCallback?.invoke()
            eventEmitter?.invoke(
                mapOf(
                    "type" to "state",
                    "data" to snapshot(),
                )
            )
        }
    }

    fun log(message: String, level: String = "info") {
        val entry = LogEntry(
            timestamp = timeFormat.format(Date()),
            level = level,
            message = message,
        )
        synchronized(logs) {
            logs.addFirst(entry)
            while (logs.size > 80) {
                logs.removeLast()
            }
        }
        mainHandler.post {
            eventEmitter?.invoke(
                mapOf(
                    "type" to "log",
                    "data" to entry.toMap(),
                )
            )
        }
    }

    fun resetCounters() {
        searchCount = 0
        tiktokAdsClosed = 0
        pineAdsClosed = 0
        midAdsSkipped = 0
        tiktokStatus = "Siap"
        pineStatus = "Siap"
        searchStatus = "Siap"
        log("Counter di-reset.")
        emitState()
    }

    fun setMode(mode: AutomationMode) {
        config = config.copy(mode = mode)
        pauseReason = null
        tiktokStatus = "Siap"
        pineStatus = "Siap"
        searchStatus = "Siap"
        log("Mode diganti ke: ${mode.label}")
        emitState()
    }

    fun start(mode: AutomationMode? = null) {
        if (mode != null) {
            config = config.copy(mode = mode)
        }
        isRunning = true
        isPaused = false
        pauseReason = null
        log("Otomasi dimulai (${config.mode.label}).")
        emitState()
    }

    fun pause(reason: String? = null) {
        if (!isRunning) return
        isPaused = true
        pauseReason = reason
        if (reason != null) {
            log("Dijeda: $reason", "warn")
        } else {
            log("Otomasi dijeda.")
        }
        emitState()
    }

    fun resume() {
        if (!isRunning) {
            start()
            return
        }
        isPaused = false
        pauseReason = null
        log("Otomasi dilanjutkan.")
        emitState()
    }

    fun stop() {
        isRunning = false
        isPaused = false
        pauseReason = null
        tiktokStatus = "Berhenti"
        pineStatus = "Berhenti"
        searchStatus = "Berhenti"
        log("Otomasi dihentikan.")
        emitState()
    }
}
