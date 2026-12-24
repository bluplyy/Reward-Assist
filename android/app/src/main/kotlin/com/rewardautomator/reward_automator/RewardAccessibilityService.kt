package com.rewardautomator.reward_automator

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlin.math.roundToInt
import kotlin.random.Random

class RewardAccessibilityService : AccessibilityService() {

    private enum class PanePhase {
        IDLE,
        OPENING_AD,
        WATCHING_REWARD,
        REWARD_READY,
        MID_AD_WAITING,
        COOLDOWN,
    }

    private data class PaneTracker(
        var phase: PanePhase = PanePhase.IDLE,
        var phaseStartedMs: Long = 0L,
        var targetWaitMs: Long = 0L,
        var lastActionMs: Long = 0L,
        var retryCount: Int = 0,
        var lastSignature: String = "",
        var quotaLogged: Boolean = false,
        var visualMissCount: Int = 0,
        var visualEmptyScans: Int = 0,
        var visualLimitLogged: Boolean = false,
        var lastSkipTontonLogMs: Long = 0L,
        var lastDiagLogMs: Long = 0L,
    ) {
        fun reset() {
            phase = PanePhase.IDLE
            phaseStartedMs = 0L
            targetWaitMs = 0L
            retryCount = 0
            lastSignature = ""
            quotaLogged = false
        }

        fun resetAll() {
            reset()
            visualMissCount = 0
            visualEmptyScans = 0
            visualLimitLogged = false
            lastSkipTontonLogMs = 0L
            lastDiagLogMs = 0L
        }
    }

    private enum class SearchPhase {
        OPENING_INPUT,
        INPUT_READY,
        SUBMITTING,
        VERIFY_SUBMIT,
        WAITING_REWARD,
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var dispatcher: GestureDispatcher

    private val tiktokPane = PaneTracker()
    private val pinePane = PaneTracker()

    private var searchPhase = SearchPhase.INPUT_READY
    private var searchWaitStartMs = 0L
    private var searchTargetWaitMs = 0L
    private var searchSubmitMethod = ""
    private var searchSubmitRetries = 0
    private var openInputRetries = 0
    private var lastSearchChar: String = ""
    private var currentSearchQuery: String = ""
    private val charPool = ArrayList<String>()

    private var lastMode: AutomationMode? = null
    private var lastWasRunning = false
    private var screenshotInFlight = false
    private var lastScreenshotMs = 0L
    private var screenshotPermissionWarned = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            try {
                performTick()
            } catch (t: Throwable) {
                AutomationBus.log("Error siklus: ${t.message}", "error")
            } finally {
                val delayMs = when {
                    !AutomationBus.isRunning || AutomationBus.isPaused -> 1200L
                    searchPhase == SearchPhase.OPENING_INPUT ||
                        searchPhase == SearchPhase.SUBMITTING ||
                        searchPhase == SearchPhase.VERIFY_SUBMIT -> 550L
                    else -> 900L
                }
                handler.postDelayed(this, delayMs)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        dispatcher = GestureDispatcher(this)
        AutomationBus.config = AutomationConfig.load(this)
        AutomationBus.serviceConnected = true
        AutomationBus.log("AccessibilityService terhubung.")
        AutomationBus.emitState()
        handler.removeCallbacks(tickRunnable)
        handler.postDelayed(tickRunnable, 600L)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Periodic tick handles state consistently across split-screen windows.
    }

    override fun onInterrupt() {
        AutomationBus.log("AccessibilityService diinterupsi sistem.", "warn")
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(tickRunnable)
        if (::dispatcher.isInitialized) dispatcher.clear()
        AutomationBus.serviceConnected = false
        AutomationBus.emitState()
        if (instance === this) instance = null
    }

    private fun performTick() {
        val cfg = AutomationBus.config
        val running = AutomationBus.isRunning && !AutomationBus.isPaused

        if (!running) {
            if (lastWasRunning) {
                tiktokPane.resetAll()
                pinePane.resetAll()
                searchPhase = SearchPhase.OPENING_INPUT
                openInputRetries = 0
                currentSearchQuery = ""
                if (::dispatcher.isInitialized) dispatcher.clear()
                lastWasRunning = false
                screenshotPermissionWarned = false
            }
            return
        }

        if (!lastWasRunning || lastMode != cfg.mode) {
            tiktokPane.resetAll()
            pinePane.resetAll()
            searchPhase = SearchPhase.OPENING_INPUT
            openInputRetries = 0
            currentSearchQuery = ""
            lastWasRunning = true
            lastMode = cfg.mode
            screenshotPermissionWarned = false
        }

        val analyses = collectAppAnalyses(cfg)
        if (analyses.isEmpty()) {
            AutomationBus.tiktokStatus = "App tidak terlihat"
            AutomationBus.pineStatus = "App tidak terlihat"
            AutomationBus.searchStatus = "Buka TikTok"
            AutomationBus.emitState()
            return
        }

        if (cfg.pauseOnCaptcha) {
            val captchaHit = analyses.entries.firstOrNull { it.value.hasCaptcha }
            if (captchaHit != null) {
                AutomationBus.pause("Verifikasi/CAPTCHA terdeteksi di ${captchaHit.key.label}")
                return
            }
        }

        when (cfg.mode) {
            AutomationMode.REWARD_AD -> runRewardAdMode(analyses, cfg)
            AutomationMode.DRAMA_WATCH -> runDramaWatchMode(analyses, cfg)
            AutomationMode.TIKTOK_SEARCH -> runTikTokSearchMode(analyses, cfg)
        }

        AutomationBus.emitState()
    }

    private fun collectAppAnalyses(cfg: AutomationConfig): Map<AppKind, ScreenAnalysis> {
        val result = LinkedHashMap<AppKind, ScreenAnalysis>()
        val dm = getScreenMetrics()
        val midY = dm.heightPixels / 2

        val winList: List<AccessibilityWindowInfo> = try {
            windows ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }

        val appWindows = winList.filter { w ->
            w.type == AccessibilityWindowInfo.TYPE_APPLICATION && w.root != null
        }

        if (appWindows.isEmpty()) {
            val root = rootInActiveWindow ?: return result
            val pkg = root.packageName?.toString().orEmpty()
            if (pkg == packageName) return result
            val bounds = Rect().also { root.getBoundsInScreen(it) }
            if (bounds.isEmpty) bounds.set(0, 0, dm.widthPixels, dm.heightPixels)
            val kind = classifyPackage(pkg, bounds, midY, cfg)
            if (kind != AppKind.UNKNOWN) {
                result[kind] = ScreenAnalyzer.analyze(root, pkg, bounds)
            }
            return result
        }

        for (win in appWindows) {
            val root = win.root ?: continue
            val pkg = root.packageName?.toString().orEmpty()
            if (pkg == packageName || pkg == "com.android.systemui") continue

            val bounds = Rect()
            win.getBoundsInScreen(bounds)
            if (bounds.width() < 100 || bounds.height() < 100) continue

            val kind = classifyPackage(pkg, bounds, midY, cfg)
            if (kind != AppKind.UNKNOWN && !result.containsKey(kind)) {
                result[kind] = ScreenAnalyzer.analyze(root, pkg, bounds)
            }
        }
        return result
    }

    private fun classifyPackage(
        pkg: String,
        bounds: Rect,
        midY: Int,
        cfg: AutomationConfig,
    ): AppKind {
        val p = pkg.lowercase()
        if (cfg.tiktokPackages.any { p == it.lowercase() }) return AppKind.TIKTOK
        if (cfg.pineDramaPackages.any { p == it.lowercase() }) return AppKind.PINE_DRAMA

        // Helpful fallback substring detection if variant package name is used
        if (p.contains("ttmd") || p.contains("pinedrama") || p.contains("pine.drama")) return AppKind.PINE_DRAMA
        if (p.contains("tiktok") || p.contains("musically") || p.contains("trill")) return AppKind.TIKTOK

        // Only use top/bottom fallback when clearly split-screen height
        val screenH = getScreenMetrics().heightPixels
        if (bounds.height() < screenH * 0.72) {
            val mapped = if (bounds.centerY() < midY) cfg.fallbackTopApp else cfg.fallbackBottomApp
            return when (mapped) {
                "TIKTOK" -> AppKind.TIKTOK
                "PINE_DRAMA" -> AppKind.PINE_DRAMA
                else -> AppKind.UNKNOWN
            }
        }
        return AppKind.UNKNOWN
    }

    private fun runRewardAdMode(analyses: Map<AppKind, ScreenAnalysis>, cfg: AutomationConfig) {
        val visualTargets = ArrayList<Pair<AppKind, Rect>>(2)

        val tiktokNeedsVisual = handleRewardPane(
            app = AppKind.TIKTOK,
            analysis = analyses[AppKind.TIKTOK],
            tracker = tiktokPane,
            durationSec = cfg.tiktokAdSeconds,
            bufferSec = cfg.tiktokAdBufferSeconds,
            cfg = cfg,
        )
        if (tiktokNeedsVisual) {
            analyses[AppKind.TIKTOK]?.let { visualTargets.add(AppKind.TIKTOK to Rect(it.windowBounds)) }
        }

        val pineNeedsVisual = handleRewardPane(
            app = AppKind.PINE_DRAMA,
            analysis = analyses[AppKind.PINE_DRAMA],
            tracker = pinePane,
            durationSec = cfg.pineDramaAdSeconds,
            bufferSec = cfg.pineDramaAdBufferSeconds,
            cfg = cfg,
        )
        if (pineNeedsVisual) {
            analyses[AppKind.PINE_DRAMA]?.let { visualTargets.add(AppKind.PINE_DRAMA to Rect(it.windowBounds)) }
        }

        if (visualTargets.isNotEmpty()) {
            requestVisualStartScan(visualTargets, cfg)
        }
    }

    /**
     * Returns true when node detection did not find a "Mulai" button and this pane is
     * eligible for visual red-pill detection via takeScreenshot() (API 30+).
     */
    private fun handleRewardPane(
        app: AppKind,
        analysis: ScreenAnalysis?,
        tracker: PaneTracker,
        durationSec: Int,
        bufferSec: Int,
        cfg: AutomationConfig,
    ): Boolean {
        val now = System.currentTimeMillis()
        if (analysis == null) {
            setPaneStatus(app, "Tidak terdeteksi")
            return false
        }

        if (tracker.phase == PanePhase.COOLDOWN) {
            val elapsed = now - tracker.phaseStartedMs
            // Fast-loop: if the task page with a confirmed "Mulai" node is already back after X, proceed immediately
            val taskPageReady = elapsed >= 850L && analysis.isRewardTaskPage && analysis.rewardStartButtonNode != null
            if (!taskPageReady) {
                val remain = (tracker.targetWaitMs - elapsed) / 1000.0
                if (remain > 0) {
                    setPaneStatus(app, "Jeda ${String.format("%.1f", remain)}d")
                    return false
                }
            }
            tracker.reset()
        }

        // Priority 0: Reward Task Page ("Tonton iklan setiap hari (X/Y)" + red button "Mulai")
        if (analysis.isRewardTaskPage) {
            val done = analysis.rewardTaskDone
            val total = analysis.rewardTaskTotal
            if (analysis.isDailyAdQuotaReached) {
                if (!tracker.quotaLogged) {
                    tracker.quotaLogged = true
                    AutomationBus.log("${app.label}: kuota iklan harian selesai ($done/$total).")
                }
                setPaneStatus(app, "Selesai $done/$total")
                return false
            }

            if (tracker.phase == PanePhase.OPENING_AD) {
                val elapsed = now - tracker.phaseStartedMs
                if (elapsed < tracker.targetWaitMs) {
                    val s = String.format("%.1f", (tracker.targetWaitMs - elapsed) / 1000.0)
                    setPaneStatus(app, "Muat iklan ${s}d")
                    return false
                }
                // Ad didn't open within wait window; allow retry tap on "Mulai"
                tracker.phase = PanePhase.IDLE
            }

            val startNode = analysis.rewardStartButtonNode
            if (startNode != null) {
                tapStartAdButton(
                    app = app,
                    startNode = startNode,
                    fallbackPt = null,
                    source = analysis.rewardStartSource,
                    tracker = tracker,
                    cfg = cfg,
                    done = done,
                    total = total,
                    isVisual = false,
                )
                return false
            }

            // On Android 11+ (API 30+), ALWAYS verify visually that the red button says "Mulai"
            // (and NOT "Tonton") instead of blind-tapping row_fallback!
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && analysis.rewardStartFallbackPoint != null) {
                tapStartAdButton(
                    app = app,
                    startNode = null,
                    fallbackPt = analysis.rewardStartFallbackPoint,
                    source = analysis.rewardStartSource,
                    tracker = tracker,
                    cfg = cfg,
                    done = done,
                    total = total,
                    isVisual = false,
                )
                return false
            }

            if (tracker.visualMissCount < 3) {
                return queueVisualStatus(app, tracker)
            }
            setPaneStatus(app, "Cek tombol Mulai")
            return false
        }

        // Priority 1: Reward completion text visible!
        if (analysis.hasRewardCompleted) {
            tracker.visualMissCount = 0
            tracker.visualEmptyScans = 0
            tracker.visualLimitLogged = false
            if (tracker.phase != PanePhase.REWARD_READY) {
                tracker.phase = PanePhase.REWARD_READY
                tracker.phaseStartedMs = now
                tracker.targetWaitMs = jitterMs(500L, cfg.randomJitterMs)
                AutomationBus.log("${app.label}: poin selesai terdeteksi (${analysis.rewardTextMatched ?: "OK"}).")
            }
            val elapsed = now - tracker.phaseStartedMs
            if (elapsed >= tracker.targetWaitMs) {
                closeAdPane(app, analysis, tracker, cfg, reason = "teks poin selesai")
            } else {
                setPaneStatus(app, "Siap tutup X...")
            }
            return false
        }

        // Priority 2: Reward countdown active OR sponsored ad inside Reward Mode
        // (Remember: in Reward Mode we NEVER swipe up; we only close with X after timer+buffer!)
        val adLikeScreen = analysis.hasRewardActive || analysis.hasSponsoredMarker
        if (adLikeScreen) {
            tracker.visualMissCount = 0
            tracker.visualEmptyScans = 0
            tracker.visualLimitLogged = false
            if (tracker.phase != PanePhase.WATCHING_REWARD) {
                tracker.phase = PanePhase.WATCHING_REWARD
                tracker.phaseStartedMs = now
                val baseMs = (durationSec + bufferSec) * 1000L
                tracker.targetWaitMs = baseMs + jitterMs(0L, cfg.randomJitterMs)
                tracker.lastSignature = analysis.signature
                AutomationBus.log("${app.label}: iklan reward mulai (${durationSec}d + ${bufferSec}d buffer).")
            }

            val elapsedSec = ((now - tracker.phaseStartedMs) / 1000L).toInt()
            val targetSec = (tracker.targetWaitMs / 1000L).toInt().coerceAtLeast(1)
            setPaneStatus(app, "Iklan ${elapsedSec}d/${targetSec}d")

            if (now - tracker.phaseStartedMs >= tracker.targetWaitMs) {
                closeAdPane(app, analysis, tracker, cfg, reason = "timer fallback (${targetSec}d)")
            }
            return false
        }

        // Transition screen while ad is loading after tapping "Mulai"
        if (tracker.phase == PanePhase.OPENING_AD) {
            val elapsed = now - tracker.phaseStartedMs
            if (elapsed < tracker.targetWaitMs) {
                val s = String.format("%.1f", (tracker.targetWaitMs - elapsed) / 1000.0)
                setPaneStatus(app, "Muat iklan ${s}d")
                return false
            }
            tracker.reset()
        }

        // Normal/WebView screen where neither ad markers nor "Mulai" text nodes were exposed
        if (tracker.phase != PanePhase.IDLE) {
            tracker.reset()
        }

        if (now - tracker.lastDiagLogMs >= 12000L) {
            tracker.lastDiagLogMs = now
            val preview = analysis.sampleTexts.take(3).joinToString(" | ").ifEmpty { "kosong" }
            AutomationBus.log("${app.label}: cek visual tombol Mulai (teks node: $preview).")
        }

        if (tracker.visualMissCount < 3) {
            return queueVisualStatus(app, tracker)
        }
        if (!tracker.visualLimitLogged) {
            tracker.visualLimitLogged = true
            AutomationBus.log("${app.label}: tap visual 3x belum membuka iklan. Cek posisi tombol Mulai.", "warn")
        }
        setPaneStatus(app, "Cek tombol Mulai")
        return false
    }

    private fun queueVisualStatus(app: AppKind, tracker: PaneTracker): Boolean {
        val currentStatus = if (app == AppKind.TIKTOK) AutomationBus.tiktokStatus else AutomationBus.pineStatus
        when {
            tracker.visualEmptyScans >= 3 -> {
                if (currentStatus != "Skip Tonton") {
                    setPaneStatus(app, "Mulai tak terlihat")
                }
            }
            currentStatus == "Skip Tonton" -> {
                // Keep "Skip Tonton" visible instead of overwriting with "Scan..."
            }
            else -> {
                val attempt = (tracker.visualEmptyScans + 1).coerceAtMost(3)
                setPaneStatus(app, "Scan $attempt/3")
            }
        }
        return true
    }

    private fun tapStartAdButton(
        app: AppKind,
        startNode: NodeSnapshot?,
        fallbackPt: PointF?,
        source: String,
        tracker: PaneTracker,
        cfg: AutomationConfig,
        done: Int?,
        total: Int?,
        isVisual: Boolean,
    ) {
        val now = System.currentTimeMillis()
        tracker.phase = PanePhase.OPENING_AD
        tracker.phaseStartedMs = now
        tracker.targetWaitMs = 4200L + jitterMs(0L, cfg.randomJitterMs)
        tracker.lastActionMs = now
        tracker.quotaLogged = false
        tracker.visualEmptyScans = 0
        if (isVisual) {
            tracker.visualMissCount += 1
        } else {
            tracker.visualMissCount = 0
            tracker.visualLimitLogged = false
        }

        val quotaText = if (done != null && total != null) " ($done/$total)" else ""
        val cx = startNode?.bounds?.exactCenterX() ?: fallbackPt!!.x
        val cy = startNode?.bounds?.exactCenterY() ?: fallbackPt!!.y

        // Use real gesture tap so red WebView "Mulai" buttons fire reliably without double-clicks
        dispatcher.enqueueTap(cx, cy) { ok ->
            if (ok) {
                AutomationBus.log("${app.label}: tap Mulai$quotaText [$source] (${cx.roundToInt()},${cy.roundToInt()}).")
            } else {
                val fallbackClicked = startNode?.node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
                if (fallbackClicked) {
                    AutomationBus.log("${app.label}: klik Mulai$quotaText (node).")
                } else {
                    AutomationBus.log("${app.label}: gagal tap Mulai [$source].", "warn")
                }
            }
        }
        setPaneStatus(app, "Mulai$quotaText")
    }

    private fun closeAdPane(
        app: AppKind,
        analysis: ScreenAnalysis,
        tracker: PaneTracker,
        cfg: AutomationConfig,
        reason: String,
    ) {
        val now = System.currentTimeMillis()
        tracker.phase = PanePhase.COOLDOWN
        tracker.phaseStartedMs = now
        tracker.targetWaitMs = 1800L + jitterMs(0L, cfg.randomJitterMs)
        tracker.lastActionMs = now
        tracker.visualMissCount = 0
        tracker.visualEmptyScans = 0
        tracker.visualLimitLogged = false

        val node = analysis.closeButtonNode
        if (node != null) {
            val clicked = node.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (clicked) {
                incrementAdClosed(app)
                AutomationBus.log("${app.label}: tap tombol X via node ($reason).")
                setPaneStatus(app, "X diklik")
                return
            }
            // If node itself isn't clickable directly, tap its center via gesture
            val cx = node.bounds.exactCenterX()
            val cy = node.bounds.exactCenterY()
            dispatcher.enqueueTap(cx, cy) { ok ->
                if (ok) {
                    incrementAdClosed(app)
                    AutomationBus.log("${app.label}: tap X di (${cx.roundToInt()},${cy.roundToInt()}) ($reason).")
                } else {
                    AutomationBus.log("${app.label}: gagal tap X.", "warn")
                }
            }
            setPaneStatus(app, "Menutup X...")
            return
        }

        if (cfg.useFallbackCloseCoords) {
            val b = analysis.windowBounds
            val fx = (b.left + b.width() * cfg.closeButtonRelX).toFloat()
            val fy = (b.top + b.height() * cfg.closeButtonRelY).toFloat()
            dispatcher.enqueueTap(fx, fy) { ok ->
                if (ok) {
                    incrementAdClosed(app)
                    AutomationBus.log("${app.label}: tap fallback X (${fx.roundToInt()},${fy.roundToInt()}) ($reason).")
                } else {
                    AutomationBus.log("${app.label}: gagal tap fallback X.", "warn")
                }
            }
            setPaneStatus(app, "Fallback X...")
        } else {
            AutomationBus.log("${app.label}: tombol X tidak ditemukan & fallback nonaktif.", "warn")
            setPaneStatus(app, "X tak ditemukan")
        }
    }

    private fun runDramaWatchMode(analyses: Map<AppKind, ScreenAnalysis>, cfg: AutomationConfig) {
        handleDramaPane(AppKind.TIKTOK, analyses[AppKind.TIKTOK], tiktokPane, cfg)
        handleDramaPane(AppKind.PINE_DRAMA, analyses[AppKind.PINE_DRAMA], pinePane, cfg)
    }

    private fun handleDramaPane(
        app: AppKind,
        analysis: ScreenAnalysis?,
        tracker: PaneTracker,
        cfg: AutomationConfig,
    ) {
        val now = System.currentTimeMillis()
        if (analysis == null) {
            setPaneStatus(app, "Tidak terdeteksi")
            return
        }

        if (tracker.phase == PanePhase.COOLDOWN) {
            val remain = (tracker.targetWaitMs - (now - tracker.phaseStartedMs)) / 1000.0
            if (remain > 0) {
                setPaneStatus(app, "Cek ulang ${String.format("%.1f", remain)}d")
                return
            }
            // If ad is still visible after cooldown, retry up to max retries
            if (analysis.isMidEpisodeAd && tracker.retryCount < cfg.midAdMaxRetries) {
                tracker.phase = PanePhase.MID_AD_WAITING
                tracker.phaseStartedMs = now
                tracker.targetWaitMs = 1500L + jitterMs(0L, cfg.randomJitterMs)
                setPaneStatus(app, "Retry ${tracker.retryCount + 1}/${cfg.midAdMaxRetries}")
                return
            }
            tracker.reset()
        }

        // Never skip a reward ad banner!
        if (analysis.isRewardScreen) {
            tracker.reset()
            setPaneStatus(app, "Iklan reward (diabaikan)")
            return
        }

        if (analysis.isMidEpisodeAd) {
            if (tracker.phase != PanePhase.MID_AD_WAITING) {
                tracker.phase = PanePhase.MID_AD_WAITING
                tracker.phaseStartedMs = now
                val baseMs = (cfg.midAdLockSeconds + cfg.midAdBufferSeconds) * 1000L
                tracker.targetWaitMs = baseMs + jitterMs(0L, cfg.randomJitterMs)
                tracker.retryCount = 0
                AutomationBus.log("${app.label}: iklan sela drama terdeteksi (${analysis.sponsoredTextMatched ?: "ad"}), tunggu ${tracker.targetWaitMs / 1000}d.")
            }

            val elapsedSec = ((now - tracker.phaseStartedMs) / 1000L).toInt()
            val targetSec = (tracker.targetWaitMs / 1000L).toInt().coerceAtLeast(1)
            setPaneStatus(app, "Skip ${elapsedSec}d/${targetSec}d")

            if (now - tracker.phaseStartedMs >= tracker.targetWaitMs) {
                skipMidEpisodeAd(app, analysis, tracker, cfg)
            }
            return
        }

        if (tracker.phase != PanePhase.IDLE) {
            tracker.reset()
        }
        setPaneStatus(app, "Drama berjalan")
    }

    private fun skipMidEpisodeAd(
        app: AppKind,
        analysis: ScreenAnalysis,
        tracker: PaneTracker,
        cfg: AutomationConfig,
    ) {
        val now = System.currentTimeMillis()
        tracker.phase = PanePhase.COOLDOWN
        tracker.phaseStartedMs = now
        tracker.targetWaitMs = 2600L + jitterMs(0L, cfg.randomJitterMs)
        tracker.retryCount += 1

        // If an explicit "Lewati" / "Skip" button exists, tap it first
        val skipNode = analysis.skipButtonNode
        if (skipNode != null) {
            val clicked = skipNode.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (clicked) {
                AutomationBus.midAdsSkipped += 1
                AutomationBus.log("${app.label}: skip iklan sela via tombol Lewati.")
                setPaneStatus(app, "Lewati diklik")
                return
            }
        }

        val b = analysis.windowBounds
        val cx = b.exactCenterX()
        val startY = b.top + b.height() * 0.80f
        val endY = b.top + b.height() * 0.22f
        dispatcher.enqueueSwipe(cx, startY, cx, endY, durationMs = 340L) { ok ->
            if (ok) {
                AutomationBus.midAdsSkipped += 1
                AutomationBus.log("${app.label}: swipe ke atas melewati iklan sela (percobaan ${tracker.retryCount}).")
            } else {
                AutomationBus.log("${app.label}: gagal swipe iklan sela.", "warn")
            }
        }
        setPaneStatus(app, "Swipe atas...")
    }

    private fun runTikTokSearchMode(analyses: Map<AppKind, ScreenAnalysis>, cfg: AutomationConfig) {
        val tiktok = analyses[AppKind.TIKTOK]
        if (tiktok == null) {
            AutomationBus.searchStatus = "Buka TikTok"
            return
        }

        if (AutomationBus.searchCount >= cfg.searchTargetCount) {
            AutomationBus.searchStatus = "Selesai ${AutomationBus.searchCount}/${cfg.searchTargetCount}"
            AutomationBus.log("Target ${cfg.searchTargetCount} pencarian TikTok tercapai!")
            AutomationBus.stop()
            return
        }

        val now = System.currentTimeMillis()
        when (searchPhase) {
            SearchPhase.WAITING_REWARD -> {
                val remainMs = searchTargetWaitMs - (now - searchWaitStartMs)
                if (remainMs > 0) {
                    val s = String.format("%.1f", remainMs / 1000.0)
                    AutomationBus.searchStatus = "${AutomationBus.searchCount}/${cfg.searchTargetCount} • tunggu ${s}d"
                    return
                }
                AutomationBus.searchCount += 1
                AutomationBus.log("Pencarian #${AutomationBus.searchCount}/${cfg.searchTargetCount} (\"$lastSearchChar\") selesai.")
                if (AutomationBus.searchCount >= cfg.searchTargetCount) {
                    AutomationBus.searchStatus = "Selesai ${AutomationBus.searchCount}/${cfg.searchTargetCount}"
                    AutomationBus.stop()
                    return
                }
                // Next loop always starts by tapping the top search bar first
                searchPhase = SearchPhase.OPENING_INPUT
                searchWaitStartMs = 0L
                searchTargetWaitMs = 0L
                openInputRetries = 0
                AutomationBus.searchStatus = "${AutomationBus.searchCount}/${cfg.searchTargetCount} • tap search bar..."
            }

            SearchPhase.OPENING_INPUT -> {
                if (searchTargetWaitMs > 0L && (now - searchWaitStartMs) < searchTargetWaitMs) {
                    return
                }

                // After tapping once (openInputRetries >= 1), proceed as soon as input/keyboard is ready
                if (openInputRetries >= 1 && (findKeyboardWindow() != null || tiktok.searchInputNode != null)) {
                    openInputRetries = 0
                    searchWaitStartMs = 0L
                    searchTargetWaitMs = 0L
                    searchPhase = SearchPhase.INPUT_READY
                    return
                }

                // Step 1: Always tap the top search bar first!
                val barTarget = tiktok.searchInputNode ?: tiktok.searchBarFallbackNode
                if (barTarget != null && openInputRetries < 3) {
                    openInputRetries += 1
                    val cx = barTarget.bounds.exactCenterX()
                    val cy = barTarget.bounds.exactCenterY()
                    dispatcher.enqueueTap(cx, cy) { ok ->
                        if (ok) {
                            AutomationBus.log("Tap kolom search (${cx.roundToInt()},${cy.roundToInt()}).")
                        } else {
                            barTarget.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        }
                    }
                    searchWaitStartMs = now
                    searchTargetWaitMs = jitterMs(480L, (cfg.randomJitterMs / 3).coerceAtLeast(0))
                    AutomationBus.searchStatus = "${AutomationBus.searchCount}/${cfg.searchTargetCount} • tap search ($openInputRetries)"
                    return
                }

                // If search bar wasn't found after retries, check fallback or ask user
                if (tiktok.searchInputNode != null) {
                    openInputRetries = 0
                    searchPhase = SearchPhase.INPUT_READY
                } else {
                    AutomationBus.searchStatus = "Buka kolom Cari TikTok"
                }
            }

            SearchPhase.INPUT_READY -> {
                val input = tiktok.searchInputNode
                if (input == null) {
                    openInputRetries = 0
                    searchWaitStartMs = 0L
                    searchTargetWaitMs = 0L
                    searchPhase = SearchPhase.OPENING_INPUT
                    AutomationBus.searchStatus = "${AutomationBus.searchCount}/${cfg.searchTargetCount} • cari kolom..."
                    return
                }

                // Step 2: Type 1 random letter/number (stacked onto existing text)
                val nextChar = nextSearchChar()
                lastSearchChar = nextChar

                input.node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)

                val isHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && input.node.isShowingHintText
                val existingText = if (!isHint) input.node.text?.toString().orEmpty() else ""
                val baseQuery = if (existingText.isNotEmpty()) existingText else currentSearchQuery
                val combinedQuery = baseQuery + nextChar
                currentSearchQuery = combinedQuery

                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, combinedQuery)
                }
                var typed = input.node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

                if (typed) {
                    val selArgs = Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, combinedQuery.length)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, combinedQuery.length)
                    }
                    input.node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
                } else {
                    val endPos = existingText.length
                    val selArgs = Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, endPos)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, endPos)
                    }
                    input.node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("search_char", nextChar))
                    typed = input.node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                }

                if (!typed) {
                    AutomationBus.searchStatus = "Gagal isi teks cari"
                    AutomationBus.log("Gagal mengisi kolom pencarian TikTok.", "warn")
                    return
                }

                // Wait briefly so the keyboard settles before pressing its bottom-right Search/Enter key
                searchPhase = SearchPhase.SUBMITTING
                searchWaitStartMs = now
                searchTargetWaitMs = jitterMs(350L, (cfg.randomJitterMs / 4).coerceAtLeast(0))
                searchSubmitRetries = 0
                searchSubmitMethod = ""
                AutomationBus.searchStatus = "${AutomationBus.searchCount}/${cfg.searchTargetCount} • +\"$nextChar\" (${combinedQuery.length})"
            }

            SearchPhase.SUBMITTING -> {
                if (now - searchWaitStartMs < searchTargetWaitMs) return
                val imeOpen = findKeyboardWindow() != null
                if (!imeOpen && searchSubmitRetries == 0) {
                    val barTarget = tiktok.searchInputNode ?: tiktok.searchBarFallbackNode
                    if (barTarget != null) {
                        searchSubmitRetries = 1
                        dispatcher.enqueueTap(barTarget.bounds.exactCenterX(), barTarget.bounds.exactCenterY())
                        searchWaitStartMs = now
                        searchTargetWaitMs = 550L
                        AutomationBus.searchStatus = "${AutomationBus.searchCount}/${cfg.searchTargetCount} • buka keyboard..."
                        return
                    }
                }
                // Step 3: Press keyboard bottom-right Enter / magnifying glass Search button
                val method = submitSearch(tiktok, allowImeAction = true)
                searchSubmitMethod = method
                searchSubmitRetries += 1
                beginSearchRewardWait(now, cfg, method)
            }

            SearchPhase.VERIFY_SUBMIT -> {
                if (now - searchWaitStartMs < searchTargetWaitMs) return
                beginSearchRewardWait(now, cfg, searchSubmitMethod)
            }
        }
    }

    private fun beginSearchRewardWait(now: Long, cfg: AutomationConfig, method: String) {
        // Step 4: Enforce minimum 2.0 seconds wait before next loop
        val waitSec = (cfg.searchWaitSeconds + cfg.searchBufferSeconds).coerceAtLeast(2.0)
        val waitMs = (waitSec * 1000.0).toLong()
        searchWaitStartMs = now
        searchTargetWaitMs = waitMs + jitterMs(0L, (cfg.randomJitterMs / 2).coerceAtLeast(0))
        searchPhase = SearchPhase.WAITING_REWARD
        AutomationBus.log("Enter pencarian \"$lastSearchChar\" ($method), tunggu ${String.format("%.1f", waitSec)}d.")
        AutomationBus.searchStatus = "${AutomationBus.searchCount}/${cfg.searchTargetCount} • \"$lastSearchChar\" ($method)"
    }

    private fun submitSearch(analysis: ScreenAnalysis, allowImeAction: Boolean): String {
        val (_, screenH) = getRealScreenSize()

        // Priority 1: Bottom-right Enter / Search magnifying glass key on the phone's keyboard
        val imeWindow = findKeyboardWindow()
        if (imeWindow != null) {
            val imeBounds = Rect().also { imeWindow.getBoundsInScreen(it) }
            val includesNavStrip = imeBounds.bottom >= screenH - 24
            val keyNodeBounds = findKeyboardEnterNodeBounds(imeWindow.root, imeBounds, includesNavStrip)
            if (keyNodeBounds != null) {
                dispatcher.enqueueTap(keyNodeBounds.exactCenterX(), keyNodeBounds.exactCenterY())
                return "Enter keyboard (node)"
            }
            if (imeBounds.width() > 100 && imeBounds.height() > 100) {
                // On Gboard with bottom nav/chevron strip, the Search key sits at ~23% above imeBounds.bottom
                val fromBottomRatio = if (includesNavStrip) 0.23f else 0.10f
                val enterX = imeBounds.right - imeBounds.width() * 0.08f
                val enterY = imeBounds.bottom - imeBounds.height() * fromBottomRatio
                dispatcher.enqueueTap(enterX, enterY)
                return "Enter keyboard (${enterX.roundToInt()},${enterY.roundToInt()})"
            }
        }

        // Priority 2: ACTION_IME_ENTER on fresh EditText (Android 11+ / API 30+)
        val input = analysis.searchInputNode
        if (allowImeAction && input != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            input.node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val imeAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
            if (input.node.performAction(imeAction)) {
                return "IME_ENTER"
            }
        }

        // Priority 3: TikTok "Cari" / "Search" button if visible
        val submitBtn = analysis.searchSubmitNode
        if (submitBtn != null) {
            if (submitBtn.isClickable && submitBtn.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return "tombol Cari"
            }
            dispatcher.enqueueTap(submitBtn.bounds.exactCenterX(), submitBtn.bounds.exactCenterY())
            return "tap Cari"
        }

        // Last resort fallback: bottom-right display corner where Gboard Search key sits
        val (sw, sh) = getRealScreenSize()
        dispatcher.enqueueTap(sw * 0.92f, sh * 0.91f)
        return "tap fallback Enter"
    }

    private fun findKeyboardWindow(): AccessibilityWindowInfo? {
        val winList = try {
            windows ?: return null
        } catch (_: Throwable) {
            return null
        }
        return winList.firstOrNull { w ->
            if (w.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD) return@firstOrNull false
            val rect = Rect()
            w.getBoundsInScreen(rect)
            rect.width() > 100 && rect.height() > 100
        }
    }

    private fun findKeyboardBounds(): Rect? {
        val w = findKeyboardWindow() ?: return null
        return Rect().also { w.getBoundsInScreen(it) }
    }

    private fun findKeyboardEnterNodeBounds(
        root: AccessibilityNodeInfo?,
        imeBounds: Rect,
        includesNavStrip: Boolean,
    ): Rect? {
        if (root == null) return null
        val enterKeywords = listOf("search", "cari", "enter", "go", "done", "selesai", "kirim", "send", "telusuri")
        val excludeKeywords = listOf("hide", "sembunyikan", "back", "kembali", "close", "tutup", "dismiss", "hapus", "delete", "backspace")
        val enterIdHints = listOf("key_pos_ime_action", "ime_action", "btn_search", "key_enter")
        val minX = imeBounds.right - (imeBounds.width() * 0.25f)
        val minY = imeBounds.bottom - (imeBounds.height() * 0.40f)
        val maxBottom = if (includesNavStrip) imeBounds.bottom - (imeBounds.height() * 0.08f) else imeBounds.bottom + 8f
        var best: Rect? = null
        var visited = 0

        fun scan(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 12 || visited >= 220) return
            visited += 1
            val r = Rect()
            node.getBoundsInScreen(r)
            if (node.isVisibleToUser && r.width() > 20 && r.height() > 20) {
                val inCorner = r.centerX() >= minX && r.centerY() >= minY && r.centerY() <= maxBottom
                if (inCorner) {
                    val label = "${node.text?.toString().orEmpty()} ${node.contentDescription?.toString().orEmpty()}".lowercase()
                    val vid = node.viewIdResourceName.orEmpty().lowercase()
                    val excluded = excludeKeywords.any { label.contains(it) || vid.contains(it) }
                    val hit = !excluded && (enterKeywords.any { label.contains(it) } || enterIdHints.any { vid.contains(it) })
                    if (hit && r.width() <= imeBounds.width() * 0.30f && r.height() <= imeBounds.height() * 0.40f) {
                        if (best == null || (r.centerX() + r.centerY()) > (best!!.centerX() + best!!.centerY())) {
                            best = Rect(r)
                        }
                    }
                }
            }
            val count = node.childCount
            for (i in 0 until count) {
                if (visited >= 220) break
                val child = try { node.getChild(i) } catch (_: Throwable) { null } ?: continue
                scan(child, depth + 1)
            }
        }

        return try {
            scan(root, 0)
            best
        } catch (_: Throwable) {
            null
        }
    }

    private fun nextSearchChar(): String {
        if (charPool.isEmpty()) {
            val chars = ('a'..'z').map { it.toString() } + ('0'..'9').map { it.toString() }
            charPool.addAll(chars.shuffled())
        }
        return charPool.removeAt(charPool.lastIndex)
    }

    private fun incrementAdClosed(app: AppKind) {
        if (app == AppKind.TIKTOK) {
            AutomationBus.tiktokAdsClosed += 1
        } else if (app == AppKind.PINE_DRAMA) {
            AutomationBus.pineAdsClosed += 1
        }
    }

    private fun setPaneStatus(app: AppKind, text: String) {
        when (app) {
            AppKind.TIKTOK -> AutomationBus.tiktokStatus = text
            AppKind.PINE_DRAMA -> AutomationBus.pineStatus = text
            else -> Unit
        }
    }

    private fun jitterMs(baseMs: Long, maxJitterMs: Int): Long {
        if (maxJitterMs <= 0) return baseMs
        return baseMs + Random.nextLong(0L, maxJitterMs.toLong() + 1L)
    }

    private fun getScreenMetrics(): DisplayMetrics {
        return resources.displayMetrics
    }

    private fun getRealScreenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val b = wm.maximumWindowMetrics.bounds
            b.width().coerceAtLeast(1) to b.height().coerceAtLeast(1)
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
        }
    }

    private fun requestVisualStartScan(
        targets: List<Pair<AppKind, Rect>>,
        cfg: AutomationConfig,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return
        }
        val now = System.currentTimeMillis()
        // Watchdog: recover automatically if an OEM never invokes the screenshot callback
        if (screenshotInFlight && (now - lastScreenshotMs) < 3500L) return

        // Use a gentler interval once all waiting panes hit empty scans so UI never feels stuck
        val allWaitingEmpty = targets.all { (app, _) ->
            val t = if (app == AppKind.TIKTOK) tiktokPane else pinePane
            t.visualEmptyScans >= 3
        }
        val minIntervalMs = if (allWaitingEmpty) 3200L else 1400L
        if ((now - lastScreenshotMs) < minIntervalMs) return

        screenshotInFlight = true
        lastScreenshotMs = now
        val (screenW, screenH) = getRealScreenSize()

        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        var hwBitmap: Bitmap? = null
                        var softBitmap: Bitmap? = null
                        val buffer = screenshot.hardwareBuffer
                        try {
                            if (!AutomationBus.isRunning ||
                                AutomationBus.isPaused ||
                                AutomationBus.config.mode != AutomationMode.REWARD_AD
                            ) {
                                return
                            }
                            hwBitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            softBitmap = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                            val bmp = softBitmap ?: return

                            val cbNow = System.currentTimeMillis()
                            var changed = false
                            for ((app, bounds) in targets) {
                                val tracker = if (app == AppKind.TIKTOK) tiktokPane else pinePane
                                if (tracker.phase != PanePhase.IDLE || tracker.visualMissCount >= 3) continue

                                val scan = VisualButtonDetector.scanPane(
                                    bitmap = bmp,
                                    paneBoundsInScreen = bounds,
                                    screenWidth = screenW,
                                    screenHeight = screenH,
                                )
                                val match = scan.startButton
                                if (match != null) {
                                    changed = true
                                    tapStartAdButton(
                                        app = app,
                                        startNode = null,
                                        fallbackPt = match.pointInScreen,
                                        source = "visual ${scan.debugSummary}",
                                        tracker = tracker,
                                        cfg = cfg,
                                        done = null,
                                        total = null,
                                        isVisual = true,
                                    )
                                } else if (scan.skippedTontonCount > 0) {
                                    changed = true
                                    tracker.visualEmptyScans = 0
                                    setPaneStatus(app, "Skip Tonton")
                                    if (cbNow - tracker.lastSkipTontonLogMs >= 10000L) {
                                        tracker.lastSkipTontonLogMs = cbNow
                                        AutomationBus.log(
                                            "${app.label}: lewati tombol Tonton (${scan.debugSummary}) — scroll ke tombol Mulai.",
                                        )
                                    }
                                } else {
                                    changed = true
                                    tracker.visualEmptyScans += 1
                                    if (tracker.visualEmptyScans == 3) {
                                        setPaneStatus(app, "Mulai tak terlihat")
                                        AutomationBus.log(
                                            "${app.label}: tombol Mulai belum terlihat (${scan.debugSummary}).",
                                            "warn",
                                        )
                                    } else if (tracker.visualEmptyScans < 3) {
                                        setPaneStatus(app, "Scan ${tracker.visualEmptyScans}/3")
                                    }
                                }
                            }
                            if (changed) {
                                AutomationBus.emitState()
                            }
                        } catch (t: Throwable) {
                            AutomationBus.log("Error scan visual: ${t.message}", "warn")
                        } finally {
                            softBitmap?.recycle()
                            hwBitmap?.recycle()
                            try {
                                buffer.close()
                            } catch (_: Throwable) {
                            }
                            screenshotInFlight = false
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        screenshotInFlight = false
                        if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                            // Rate-limited briefly by Android; retry cleanly on a later tick
                            lastScreenshotMs = System.currentTimeMillis()
                            return
                        }
                        if (!screenshotPermissionWarned) {
                            screenshotPermissionWarned = true
                            val hint = if (errorCode == ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS) {
                                "Matikan & nyalakan ulang izin Aksesibilitas Reward Assist."
                            } else {
                                "Kode: $errorCode"
                            }
                            AutomationBus.log("Scan visual gagal ($hint)", "warn")
                            AutomationBus.emitState()
                        }
                    }
                },
            )
        } catch (t: Throwable) {
            screenshotInFlight = false
            if (!screenshotPermissionWarned) {
                screenshotPermissionWarned = true
                AutomationBus.log("Tidak bisa ambil layar: ${t.message}", "warn")
            }
        }
    }

    fun inspectCurrentScreen(): Map<String, Any?> {
        val cfg = AutomationBus.config
        val analyses = collectAppAnalyses(cfg)
        val rawWindows = try {
            (windows ?: emptyList()).mapNotNull { w ->
                val r = w.root ?: return@mapNotNull null
                val b = Rect().also { w.getBoundsInScreen(it) }
                mapOf(
                    "package" to (r.packageName?.toString() ?: ""),
                    "type" to w.type,
                    "bounds" to "${b.left},${b.top} - ${b.right},${b.bottom}",
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }

        val detected = analyses.map { (kind, a) ->
            mapOf(
                "app" to kind.label,
                "package" to a.packageName,
                "bounds" to "${a.windowBounds.left},${a.windowBounds.top} - ${a.windowBounds.right},${a.windowBounds.bottom}",
                "rewardActive" to a.hasRewardActive,
                "rewardCompleted" to a.hasRewardCompleted,
                "taskPage" to a.isRewardTaskPage,
                "quota" to if (a.rewardTaskDone != null && a.rewardTaskTotal != null) "${a.rewardTaskDone}/${a.rewardTaskTotal}" else "",
                "startBtnFound" to a.rewardStartSource,
                "midEpisodeAd" to a.isMidEpisodeAd,
                "captcha" to a.hasCaptcha,
                "closeNodeFound" to (a.closeButtonNode != null),
                "searchInputFound" to (a.searchInputNode != null),
                "rewardText" to (a.rewardTextMatched ?: ""),
                "sponsoredText" to (a.sponsoredTextMatched ?: ""),
                "sampleTexts" to a.sampleTexts.take(10),
            )
        }

        return mapOf(
            "rawWindows" to rawWindows,
            "detected" to detected,
        )
    }

    companion object {
        @Volatile
        var instance: RewardAccessibilityService? = null
    }
}
