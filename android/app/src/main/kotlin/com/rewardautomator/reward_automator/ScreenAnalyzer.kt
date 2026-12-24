package com.rewardautomator.reward_automator

import android.graphics.PointF
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

data class NodeSnapshot(
    val node: AccessibilityNodeInfo,
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val className: String,
    val bounds: Rect,
    val isClickable: Boolean,
    val isEditable: Boolean,
) {
    val textLower: String = text.replace('\u00A0', ' ').replace("\u200B", "").lowercase(Locale.getDefault()).trim()
    val descLower: String = contentDesc.replace('\u00A0', ' ').replace("\u200B", "").lowercase(Locale.getDefault()).trim()
    val combinedLower: String = "$textLower $descLower".trim()
}

data class ScreenAnalysis(
    val packageName: String,
    val windowBounds: Rect,
    val hasCaptcha: Boolean,
    val hasRewardActive: Boolean,
    val hasRewardCompleted: Boolean,
    val hasSponsoredMarker: Boolean,
    val isRewardTaskPage: Boolean,
    val rewardTaskDone: Int?,
    val rewardTaskTotal: Int?,
    val rewardTextMatched: String?,
    val sponsoredTextMatched: String?,
    val rewardStartButtonNode: NodeSnapshot?,
    val rewardStartFallbackPoint: PointF?,
    val rewardStartSource: String,
    val closeButtonNode: NodeSnapshot?,
    val skipButtonNode: NodeSnapshot?,
    val searchInputNode: NodeSnapshot?,
    val searchBarFallbackNode: NodeSnapshot?,
    val searchClearNode: NodeSnapshot?,
    val searchSubmitNode: NodeSnapshot?,
    val sampleTexts: List<String>,
    val signature: String,
) {
    val isRewardScreen: Boolean
        get() = !isRewardTaskPage && (hasRewardActive || hasRewardCompleted)

    val isMidEpisodeAd: Boolean
        get() = !isRewardTaskPage && hasSponsoredMarker && !isRewardScreen

    val isDailyAdQuotaReached: Boolean
        get() = rewardTaskDone != null && rewardTaskTotal != null && rewardTaskTotal > 0 && rewardTaskDone >= rewardTaskTotal
}

object ScreenAnalyzer {
    private const val MAX_NODES = 800
    private const val MAX_DEPTH = 40

    private val CAPTCHA_KEYWORDS = listOf(
        "captcha",
        "verifikasi untuk melanjutkan",
        "verifikasi keamanan",
        "geser untuk menyelesaikan",
        "drag the slider",
        "verify to continue",
        "security verification",
        "pilih semua gambar",
        "select all images",
        "bukan robot",
        "i'm not a robot",
    )

    private val REWARD_ACTIVE_REGEXES = listOf(
        Regex("""watch\s+(?:for\s+)?\d+\s*s"""),
        Regex("""get\s+\d+\s*points?"""),
        Regex("""tonton\s+(?:selama\s+)?\d+\s*(?:d|dtk|detik|s)"""),
        Regex("""dapatkan\s+\d+\s*poin"""),
        Regex("""\d+\s*(?:detik|dtk|s)\s*(?:lagi|left|tersisa)"""),
        Regex("""sisa\s+\d+\s*(?:detik|dtk|d|s)"""),
        Regex("""tonton\s+iklan\s+untuk"""),
        Regex("""watch\s+ad\s+to"""),
    )

    private val REWARD_COMPLETED_REGEXES = listOf(
        Regex("""anda\s+mendapatkan\s+\d*\s*poin"""),
        Regex("""kamu\s+mendapatkan\s+\d*\s*poin"""),
        Regex("""berhasil\s+mendapatkan"""),
        Regex("""hadiah\s+diterima"""),
        Regex("""poin\s+(?:diterima|telah\s+ditambahkan|didapat)"""),
        Regex("""reward\s+(?:granted|received|earned|claimed)"""),
        Regex("""you\s+(?:got|earned|received)\s+\d*\s*points?"""),
        Regex("""earned\s+\d+\s*points?"""),
        Regex("""points?\s+(?:earned|added|received|claimed)"""),
        Regex("""selesai\s+menonton"""),
    )

    private val SPONSORED_KEYWORDS = listOf(
        "disponsori",
        "sponsored",
        "bersponsor",
        "iklan",
        "unduh sekarang",
        "pelajari selengkapnya",
        "instal sekarang",
        "beli sekarang",
        "download now",
        "learn more",
        "install now",
        "shop now",
        "geser ke atas untuk detail selengkapnya",
        "swipe up for more",
    )

    private val REWARD_TASK_PROGRESS_REGEX = Regex("""tonton\s+iklan\s+setiap\s+hari\s*\((\d+)\s*/\s*(\d+)\)""")
    private val REWARD_TASK_KEYWORDS = listOf(
        "tonton iklan setiap hari",
        "watch ads every day",
        "watch ads daily",
        "tugas harian",
        "poin anda",
        "setiap menonton",
        "menit ditonton",
        "diklaim",
        "tonton satu serial penuh",
        "tonton drama pendek",
    )
    private val START_BUTTON_WORDS = setOf("mulai", "start")
    private val FORBIDDEN_START_WORDS = listOf("tonton", "tukar", "watch", "klaim", "claim", "redeem")
    private val REPORT_EXCLUDE_WORDS = listOf(
        "laporkan",
        "report",
        "bendera",
        "flag",
        "umpan balik",
        "feedback",
        "bagikan",
        "share",
        "suka",
        "like",
        "komentar",
        "comment",
    )

    private val CLOSE_EXACT_WORDS = setOf("x", "×", "✕", "✖", "tutup", "close", "dismiss")
    private val CLOSE_VIEW_ID_HINTS = listOf("close_btn", "iv_close", "btn_close", "ad_close", "close_icon", "tt_video_ad_close", "close")
    private val SKIP_WORDS = listOf("lewati", "skip", "tutup iklan", "close ad", "lewati iklan", "skip ad")
    private val CLEAR_WORDS = listOf("hapus", "clear", "bersihkan")
    private val SEARCH_SUBMIT_WORDS = setOf("cari", "search", "telusuri", "go", "enter")
    private val SEARCH_SUBMIT_ID_HINTS = listOf("tv_search", "btn_search", "search_btn", "search_button", "right_search")

    fun analyze(
        root: AccessibilityNodeInfo?,
        packageName: String,
        windowBounds: Rect,
    ): ScreenAnalysis {
        if (root == null) {
            return ScreenAnalysis(
                packageName = packageName,
                windowBounds = windowBounds,
                hasCaptcha = false,
                hasRewardActive = false,
                hasRewardCompleted = false,
                hasSponsoredMarker = false,
                isRewardTaskPage = false,
                rewardTaskDone = null,
                rewardTaskTotal = null,
                rewardTextMatched = null,
                sponsoredTextMatched = null,
                rewardStartButtonNode = null,
                rewardStartFallbackPoint = null,
                rewardStartSource = "none",
                closeButtonNode = null,
                skipButtonNode = null,
                searchInputNode = null,
                searchBarFallbackNode = null,
                searchClearNode = null,
                searchSubmitNode = null,
                sampleTexts = emptyList(),
                signature = "",
            )
        }

        val snapshots = ArrayList<NodeSnapshot>(128)
        collectNodes(root, windowBounds, 0, snapshots)

        var hasCaptcha = false
        var hasRewardActive = false
        var hasRewardCompleted = false
        var hasSponsored = false
        var isTaskPage = false
        var taskDone: Int? = null
        var taskTotal: Int? = null
        var dailyAdRowNode: NodeSnapshot? = null
        var rewardMatch: String? = null
        var sponsoredMatch: String? = null

        val sampleTexts = ArrayList<String>(24)
        var explicitClose: NodeSnapshot? = null
        var fallbackTopRightClose: NodeSnapshot? = null
        var skipNode: NodeSnapshot? = null
        val startButtonCandidates = ArrayList<NodeSnapshot>(4)
        var searchInput: NodeSnapshot? = null
        var searchBarFallback: NodeSnapshot? = null
        var searchClear: NodeSnapshot? = null
        var searchSubmit: NodeSnapshot? = null

        val winW = windowBounds.width().coerceAtLeast(1)
        val winH = windowBounds.height().coerceAtLeast(1)

        for (snap in snapshots) {
            val lower = snap.combinedLower
            val viewIdLower = snap.viewId.lowercase(Locale.getDefault())

            if (lower.isNotEmpty() && sampleTexts.size < 20) {
                val trimmed = lower.take(80)
                if (trimmed !in sampleTexts) sampleTexts.add(trimmed)
            }

            if (!hasCaptcha && CAPTCHA_KEYWORDS.any { lower.contains(it) }) {
                hasCaptcha = true
            }

            // Reward task page detection (e.g. "Tonton iklan setiap hari (22/35)" + red "Mulai" button)
            val isRowHeightOk = snap.bounds.height() <= (winH * 0.30f)
            val progressMatch = REWARD_TASK_PROGRESS_REGEX.find(lower)
            if (progressMatch != null) {
                isTaskPage = true
                if (isRowHeightOk || dailyAdRowNode == null) {
                    dailyAdRowNode = snap
                }
                taskDone = progressMatch.groupValues[1].toIntOrNull()
                taskTotal = progressMatch.groupValues[2].toIntOrNull()
            } else if (!isTaskPage && REWARD_TASK_KEYWORDS.any { lower.contains(it) }) {
                isTaskPage = true
                if (lower.contains("tonton iklan") || lower.contains("watch ads")) {
                    if (isRowHeightOk || dailyAdRowNode == null) dailyAdRowNode = snap
                }
            } else if (lower.contains("tonton iklan setiap hari") || lower.contains("watch ads every day")) {
                isTaskPage = true
                if (isRowHeightOk || dailyAdRowNode == null) dailyAdRowNode = snap
            }

            // Match "Mulai" / "Start" checking text and contentDescription SEPARATELY so
            // WebView nodes with text="Mulai" & contentDescription="Mulai" ("mulai mulai") still match!
            // Also guard descendants so a wrapper containing "Tonton" / "Tukar" can never match.
            val isStartText =
                START_BUTTON_WORDS.contains(snap.textLower) ||
                    START_BUTTON_WORDS.contains(snap.descLower) ||
                    Regex("""^(?:mulai|start)(?:[\s,!.]|$)""").containsMatchIn(snap.textLower) ||
                    Regex("""^(?:mulai|start)(?:[\s,!.]|$)""").containsMatchIn(snap.descLower)
            val notOtherTaskButton =
                !lower.contains("tonton") &&
                    !lower.contains("tukar") &&
                    !lower.contains("watch") &&
                    !lower.contains("klaim") &&
                    !lower.contains("claim")
            if (isStartText && notOtherTaskButton && snap.bounds.height() <= (winH * 0.22f) && snap.bounds.width() <= (winW * 0.50f)) {
                if (!hasForbiddenDescendantLabel(snap.node, FORBIDDEN_START_WORDS)) {
                    startButtonCandidates.add(snap)
                }
            }

            if (!hasRewardCompleted) {
                if (REWARD_COMPLETED_REGEXES.any { it.containsMatchIn(lower) }) {
                    hasRewardCompleted = true
                    rewardMatch = snap.text.ifBlank { snap.contentDesc }.take(60)
                }
            }

            if (!hasRewardActive) {
                val isTaskDescription = lower.contains("setiap menonton") || lower.contains("every ")
                if (!isTaskDescription && REWARD_ACTIVE_REGEXES.any { it.containsMatchIn(lower) }) {
                    hasRewardActive = true
                    if (rewardMatch == null) {
                        rewardMatch = snap.text.ifBlank { snap.contentDesc }.take(60)
                    }
                }
            }

            if (!hasSponsored) {
                val hit = SPONSORED_KEYWORDS.firstOrNull { kw ->
                    if (kw == "iklan") {
                        Regex("""\biklan\b""").containsMatchIn(lower)
                    } else {
                        lower.contains(kw)
                    }
                }
                if (hit != null) {
                    hasSponsored = true
                    sponsoredMatch = hit
                }
            }

            // Skip/Close detection (strictly exclude report/flag icons)
            val isExcluded = REPORT_EXCLUDE_WORDS.any { lower.contains(it) || viewIdLower.contains(it) }
            val inTopBand = snap.bounds.centerY() <= windowBounds.top + (winH * 0.30f)
            val inRightBand = snap.bounds.centerX() >= windowBounds.left + (winW * 0.70f)

            if (!isExcluded) {
                val isExplicitSkip = SKIP_WORDS.any { lower == it || lower.startsWith("$it ") || lower.contains("lewati") }
                if (isExplicitSkip && (snap.isClickable || inTopBand) && skipNode == null) {
                    skipNode = snap
                }

                val isExplicitClose =
                    (CLOSE_EXACT_WORDS.contains(lower) ||
                        lower.contains("tutup") ||
                        lower.contains("close") ||
                        CLOSE_VIEW_ID_HINTS.any { viewIdLower.contains(it) && !viewIdLower.contains("dialog") })

                if (isExplicitClose && inTopBand && inRightBand) {
                    if (explicitClose == null || snap.bounds.centerX() > explicitClose.bounds.centerX()) {
                        explicitClose = snap
                    }
                } else if (
                    snap.isClickable &&
                    inTopBand &&
                    snap.bounds.centerX() >= windowBounds.left + (winW * 0.78f) &&
                    snap.bounds.width() in 20..(winW * 0.22f).toInt() &&
                    snap.bounds.height() in 20..(winH * 0.22f).toInt()
                ) {
                    // Pick the rightmost icon in the top-right band so we avoid the flag/report button
                    if (fallbackTopRightClose == null || snap.bounds.centerX() > fallbackTopRightClose.bounds.centerX()) {
                        fallbackTopRightClose = snap
                    }
                }
            }

            // TikTok Search helpers
            if (snap.isEditable || snap.className.contains("EditText", ignoreCase = true)) {
                if (searchInput == null || snap.bounds.top < searchInput.bounds.top) {
                    searchInput = snap
                }
            }

            // Fallback when TikTok's search results page renders the query bar as a clickable TextView/container
            val inHeaderBarBand =
                snap.bounds.centerY() in (windowBounds.top + (winH * 0.02f)).toInt()..(windowBounds.top + (winH * 0.18f)).toInt()
            if (inHeaderBarBand &&
                !isExcluded &&
                snap.isClickable &&
                snap.bounds.width() >= (winW * 0.30f).toInt() &&
                snap.bounds.width() <= (winW * 0.88f).toInt()
            ) {
                if (searchBarFallback == null || snap.bounds.top < searchBarFallback.bounds.top) {
                    searchBarFallback = snap
                }
            }

            if (snap.isClickable && inTopBand) {
                if (searchClear == null && CLEAR_WORDS.any { lower.contains(it) || viewIdLower.contains("clear") }) {
                    searchClear = snap
                }
            }

            val inSearchHeaderBand = snap.bounds.centerY() <= windowBounds.top + (winH * 0.35f)
            val isSearchSubmitCandidate =
                inSearchHeaderBand &&
                    snap.bounds.centerX() >= windowBounds.left + (winW * 0.62f) &&
                    !isExcluded &&
                    !snap.isEditable &&
                    (SEARCH_SUBMIT_WORDS.contains(lower) ||
                        SEARCH_SUBMIT_ID_HINTS.any { viewIdLower.contains(it) })

            if (isSearchSubmitCandidate) {
                val current = searchSubmit
                val betterMatch = current == null ||
                    (snap.isClickable && !current.isClickable) ||
                    (snap.isClickable == current.isClickable && snap.bounds.centerX() > current.bounds.centerX())
                if (betterMatch) {
                    searchSubmit = snap
                }
            }
        }

        // Secondary search submit lookup: any "cari"/"search" label aligned on the same row to the right of EditText
        if (searchSubmit == null && searchInput != null) {
            val inputBounds = searchInput.bounds
            val inputCenterY = inputBounds.centerY()
            val rowTolerance = inputBounds.height().coerceAtLeast(48)
            for (snap in snapshots) {
                if (snap === searchInput || snap.isEditable) continue
                val lower = snap.combinedLower
                if (!SEARCH_SUBMIT_WORDS.contains(lower)) continue
                val alignedRow = kotlin.math.abs(snap.bounds.centerY() - inputCenterY) <= rowTolerance
                val toTheRight = snap.bounds.left >= inputBounds.right - 24
                if (alignedRow && toTheRight) {
                    searchSubmit = snap
                    break
                }
            }
        }

        // If quota "(22/35)" was split into a separate node next to "Tonton iklan setiap hari", parse it too
        if (taskTotal == null && dailyAdRowNode != null) {
            val anchorY = dailyAdRowNode.bounds.centerY()
            val quotaRegex = Regex("""\(?\s*(\d{1,3})\s*/\s*(\d{1,3})\s*\)?""")
            for (snap in snapshots) {
                if (kotlin.math.abs(snap.bounds.centerY() - anchorY) > (winH * 0.14f)) continue
                val m = quotaRegex.find(snap.combinedLower) ?: continue
                val d = m.groupValues[1].toIntOrNull()
                val t = m.groupValues[2].toIntOrNull()
                if (d != null && t != null && t in 5..200 && d <= t) {
                    taskDone = d
                    taskTotal = t
                    break
                }
            }
        }

        // Pick the "Mulai" button best aligned with the "Tonton iklan setiap hari" row
        var rewardStartSource = "none"
        var rewardStartNode = if (startButtonCandidates.isNotEmpty()) {
            val anchorRow = dailyAdRowNode
            if (anchorRow != null) {
                val anchorY = anchorRow.bounds.centerY()
                startButtonCandidates
                    .filter { kotlin.math.abs(it.bounds.centerY() - anchorY) <= (winH * 0.20f) }
                    .minByOrNull { kotlin.math.abs(it.bounds.centerY() - anchorY) }
                    ?: startButtonCandidates.minByOrNull { kotlin.math.abs(it.bounds.centerY() - anchorY) }
            } else {
                // Fallback: rightmost "Mulai" button on the screen when on the task page
                if (isTaskPage) startButtonCandidates.maxByOrNull { it.bounds.centerX() } else null
            }
        } else {
            null
        }
        if (rewardStartNode != null) {
            rewardStartSource = "node"
        }

        // Secondary fallback: clickable pill button on the right side of the "Tonton iklan setiap hari" row
        // Tightened to 10% height tolerance and checks ALL descendant text to guarantee we NEVER pick "Tonton"!
        if (rewardStartNode == null && isTaskPage && dailyAdRowNode != null) {
            val anchorY = dailyAdRowNode.bounds.centerY()
            val rowRightButton = snapshots
                .filter { snap ->
                    snap !== dailyAdRowNode &&
                        snap.isClickable &&
                        snap.bounds.centerX() >= windowBounds.left + (winW * 0.62f) &&
                        kotlin.math.abs(snap.bounds.centerY() - anchorY) <= (winH * 0.10f) &&
                        snap.bounds.width() in 45..(winW * 0.40f).toInt() &&
                        snap.bounds.height() in 28..(winH * 0.16f).toInt() &&
                        !hasForbiddenDescendantLabel(snap.node, FORBIDDEN_START_WORDS)
                }
                .minByOrNull { kotlin.math.abs(it.bounds.centerY() - anchorY) }
            if (rowRightButton != null) {
                rewardStartNode = rowRightButton
                rewardStartSource = "row_btn"
            }
        }

        // Only treat screen as task page if we saw task keywords OR the daily ad row with a Mulai button
        val confirmedTaskPage = isTaskPage && (rewardStartNode != null || taskTotal != null || dailyAdRowNode != null || !hasRewardCompleted)

        // Tertiary fallback: exact coordinate of the red "Mulai" pill button to the right of "Tonton iklan setiap hari"
        // (In both TikTok and Pine Drama split-screen layouts, it sits at ~82% width aligned with that row.)
        val rewardStartFallbackPoint = if (confirmedTaskPage && rewardStartNode == null && dailyAdRowNode != null && dailyAdRowNode.bounds.height() <= (winH * 0.28f)) {
            rewardStartSource = "row_fallback"
            PointF(
                windowBounds.left + winW * 0.82f,
                dailyAdRowNode.bounds.centerY().toFloat(),
            )
        } else {
            null
        }

        // CRITICAL: On the reward task page, phrases like "Dapatkan 145 poin setiap menonton 15 detik"
        // and "Tonton iklan setiap hari" contain "dapatkan X poin" / "iklan" — NEVER treat that as an active ad!
        val safeRewardActive = if (confirmedTaskPage) false else hasRewardActive
        val safeRewardCompleted = if (confirmedTaskPage) false else (hasRewardCompleted && !hasRewardActive)
        val safeSponsored = if (confirmedTaskPage) false else hasSponsored
        val closeCandidate = if (confirmedTaskPage) null else (explicitClose ?: fallbackTopRightClose)

        val sig = buildString {
            append(packageName).append('|')
            append(
                when {
                    confirmedTaskPage -> "TASK"
                    safeRewardCompleted -> "RC"
                    safeRewardActive -> "RA"
                    safeSponsored -> "SP"
                    else -> "OK"
                }
            )
            append('|')
            append(sampleTexts.take(4).joinToString(","))
        }

        return ScreenAnalysis(
            packageName = packageName,
            windowBounds = windowBounds,
            hasCaptcha = hasCaptcha,
            hasRewardActive = safeRewardActive,
            hasRewardCompleted = safeRewardCompleted,
            hasSponsoredMarker = safeSponsored,
            isRewardTaskPage = confirmedTaskPage,
            rewardTaskDone = taskDone,
            rewardTaskTotal = taskTotal,
            rewardTextMatched = if (confirmedTaskPage) null else rewardMatch,
            sponsoredTextMatched = if (confirmedTaskPage) null else sponsoredMatch,
            rewardStartButtonNode = if (confirmedTaskPage) rewardStartNode else null,
            rewardStartFallbackPoint = rewardStartFallbackPoint,
            rewardStartSource = if (confirmedTaskPage) rewardStartSource else "none",
            closeButtonNode = closeCandidate,
            skipButtonNode = skipNode,
            searchInputNode = searchInput,
            searchBarFallbackNode = searchBarFallback,
            searchClearNode = searchClear,
            searchSubmitNode = searchSubmit,
            sampleTexts = sampleTexts,
            signature = sig,
        )
    }

    private fun hasForbiddenDescendantLabel(
        node: AccessibilityNodeInfo,
        forbidden: List<String>,
        depth: Int = 0,
    ): Boolean {
        if (depth > 6) return false
        val own = "${node.text?.toString().orEmpty()} ${node.contentDescription?.toString().orEmpty()}"
            .lowercase(Locale.getDefault())
        if (forbidden.any { own.contains(it) }) return true
        val count = node.childCount
        for (i in 0 until count) {
            val child = try {
                node.getChild(i)
            } catch (_: Throwable) {
                null
            } ?: continue
            if (hasForbiddenDescendantLabel(child, forbidden, depth + 1)) return true
        }
        return false
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo,
        windowBounds: Rect,
        depth: Int,
        out: MutableList<NodeSnapshot>,
    ) {
        if (depth > MAX_DEPTH || out.size >= MAX_NODES) return

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val isVisible = node.isVisibleToUser &&
            rect.width() > 0 &&
            rect.height() > 0 &&
            Rect.intersects(rect, windowBounds)

        if (isVisible) {
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val viewId = node.viewIdResourceName.orEmpty()
            val cls = node.className?.toString().orEmpty()
            val clickable = node.isClickable
            val editable = node.isEditable

            if (text.isNotEmpty() || desc.isNotEmpty() || clickable || editable || viewId.contains("close", ignoreCase = true)) {
                out.add(
                    NodeSnapshot(
                        node = node,
                        text = text,
                        contentDesc = desc,
                        viewId = viewId,
                        className = cls,
                        bounds = rect,
                        isClickable = clickable,
                        isEditable = editable,
                    )
                )
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            if (out.size >= MAX_NODES) break
            val child = try {
                node.getChild(i)
            } catch (_: Throwable) {
                null
            } ?: continue
            collectNodes(child, windowBounds, depth + 1, out)
        }
    }
}
