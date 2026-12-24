package com.rewardautomator.reward_automator

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Visually detects the bright red/pink "Mulai" pill button on TikTok / Pine Drama's
 * white "Tugas harian" reward page via AccessibilityService.takeScreenshot() (API 30+).
 *
 * Strictly differentiates "Mulai" from "Tonton" using refined pill bounds and full-resolution
 * glyph geometry of the white label inside each pill:
 *  - "Mulai": narrower text (~3.0-3.2 aspect, ~0.42 pill ratio), solid far-left vertical leg ('M'),
 *    top-right dot/ascender ('i'), and upper-middle-right ascender ('l').
 *  - "Tonton": wider text (~4.2+ aspect, ~0.56+ pill ratio), empty far-left below 'T' crossbar,
 *    no top-right ascender ('n'), and no 'l' ascender at ~65% x.
 */
object VisualButtonDetector {

    enum class PillLabel {
        MULAI,
        TONTON,
        OTHER,
    }

    data class DetectionResult(
        val pointInScreen: PointF,
        val pillBoundsInScreen: Rect,
        val candidateCount: Int,
        val label: PillLabel,
    )

    data class ScanResult(
        val startButton: DetectionResult?,
        val skippedTontonCount: Int,
        val skippedOtherCount: Int,
        val rawClusterCount: Int,
        val debugSummary: String,
    )

    private data class RowSpan(val y: Int, val minX: Int, val maxX: Int)

    private data class Cluster(
        var y0: Int,
        var y1: Int,
        var x0: Int,
        var x1: Int,
        var hits: Int,
    )

    fun scanPane(
        bitmap: Bitmap,
        paneBoundsInScreen: Rect,
        screenWidth: Int,
        screenHeight: Int,
    ): ScanResult {
        if (bitmap.isRecycled || screenWidth <= 0 || screenHeight <= 0) {
            return ScanResult(null, 0, 0, 0, "bitmap_empty")
        }

        val scaleX = bitmap.width.toFloat() / screenWidth.toFloat()
        val scaleY = bitmap.height.toFloat() / screenHeight.toFloat()

        val pLeft = (paneBoundsInScreen.left * scaleX).roundToInt().coerceIn(0, bitmap.width - 1)
        val pTop = (paneBoundsInScreen.top * scaleY).roundToInt().coerceIn(0, bitmap.height - 1)
        val pRight = (paneBoundsInScreen.right * scaleX).roundToInt().coerceIn(pLeft + 1, bitmap.width)
        val pBottom = (paneBoundsInScreen.bottom * scaleY).roundToInt().coerceIn(pTop + 1, bitmap.height)

        val pW = pRight - pLeft
        val pH = pBottom - pTop
        if (pW < 120 || pH < 120) {
            return ScanResult(null, 0, 0, 0, "pane_small")
        }

        val xStart = (pLeft + pW * 0.63f).roundToInt().coerceIn(pLeft, pRight - 1)
        val xEnd = (pLeft + pW * 0.97f).roundToInt().coerceIn(xStart + 1, pRight)
        val yStart = (pTop + pH * 0.08f).roundToInt().coerceIn(pTop, pBottom - 1)
        val yEnd = (pTop + pH * 0.97f).roundToInt().coerceIn(yStart + 1, pBottom)

        val xStep = max(2, pW / 240)
        val yStep = max(2, pH / 200)
        val leftWhiteOffset = max(8, (pW * 0.035f).roundToInt())
        val aboveBelowOffset = max(8, (pH * 0.022f).roundToInt())
        val maxGapY = max(12, (pH * 0.028f).roundToInt())
        val minRowSpan = (pW * 0.10f).roundToInt()

        val minPillW = (pW * 0.13f).roundToInt()
        val maxPillW = (pW * 0.36f).roundToInt()
        val minPillH = (pH * 0.032f).roundToInt()
        val maxPillH = (pH * 0.15f).roundToInt()

        val redRows = ArrayList<RowSpan>()
        var y = yStart
        while (y < yEnd) {
            var count = 0
            var minX = Int.MAX_VALUE
            var maxX = 0
            var x = xStart
            while (x < xEnd) {
                if (isTikTokRed(bitmap.getPixel(x, y))) {
                    count++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                }
                x += xStep
            }
            if (count >= 6 && (maxX - minX) >= minRowSpan) {
                val lx = (minX - leftWhiteOffset).coerceAtLeast(pLeft + 1)
                if (isLightBg(bitmap.getPixel(lx, y))) {
                    redRows.add(RowSpan(y, minX, maxX))
                }
            }
            y += yStep
        }

        if (redRows.isEmpty()) {
            return ScanResult(null, 0, 0, 0, "pill=0")
        }

        val clusters = ArrayList<Cluster>()
        var current: Cluster? = null
        for (r in redRows) {
            if (current == null || (r.y - current.y1) > maxGapY) {
                current?.let { clusters.add(it) }
                current = Cluster(r.y, r.y, r.minX, r.maxX, 1)
            } else {
                current.y1 = r.y
                current.x0 = min(current.x0, r.minX)
                current.x1 = max(current.x1, r.maxX)
                current.hits += 1
            }
        }
        current?.let { clusters.add(it) }

        val cardLeftX = (pLeft + pW * 0.10f).roundToInt().coerceIn(pLeft, pRight - 1)
        val cardLeftX2 = (pLeft + pW * 0.04f).roundToInt().coerceIn(pLeft, pRight - 1)

        var mulaiResult: DetectionResult? = null
        var mulaiCount = 0
        var tontonCount = 0
        var otherCount = 0
        val notes = ArrayList<String>(4)

        for (cl in clusters) {
            if (cl.hits < 5) continue

            val refined = refinePillBounds(bitmap, cl, pLeft, pTop, pRight, pBottom)
            val w = refined.width()
            val h = refined.height()
            if (h !in minPillH..maxPillH || w !in minPillW..maxPillW) {
                notes.add("sz=${w}x${h}")
                continue
            }

            val cx = refined.centerX()
            val cy = refined.centerY()
            val aboveY = (refined.top - aboveBelowOffset).coerceAtLeast(pTop + 1)
            val belowY = (refined.bottom + aboveBelowOffset).coerceAtMost(pBottom - 2)

            val whiteAbove = isLightBg(bitmap.getPixel(cx, aboveY))
            val whiteBelow = isLightBg(bitmap.getPixel(cx, belowY))
            val leftTaskBg = isLightBg(bitmap.getPixel(cardLeftX, cy)) || isLightBg(bitmap.getPixel(cardLeftX2, cy))
            if (!whiteAbove || !whiteBelow || !leftTaskBg) {
                notes.add("bg=${if (whiteAbove) 1 else 0}${if (whiteBelow) 1 else 0}${if (leftTaskBg) 1 else 0}")
                continue
            }

            val (label, note) = classifyPillLabel(bitmap, refined)
            notes.add(note)
            when (label) {
                PillLabel.MULAI -> {
                    mulaiCount += 1
                    if (mulaiResult == null) {
                        val cxScreen = refined.exactCenterX() / scaleX
                        val cyScreen = refined.exactCenterY() / scaleY
                        val boundsScreen = Rect(
                            (refined.left / scaleX).roundToInt(),
                            (refined.top / scaleY).roundToInt(),
                            (refined.right / scaleX).roundToInt(),
                            (refined.bottom / scaleY).roundToInt(),
                        )
                        mulaiResult = DetectionResult(
                            pointInScreen = PointF(cxScreen, cyScreen),
                            pillBoundsInScreen = boundsScreen,
                            candidateCount = 1,
                            label = PillLabel.MULAI,
                        )
                    }
                }
                PillLabel.TONTON -> tontonCount += 1
                PillLabel.OTHER -> otherCount += 1
            }
        }

        val finalResult = mulaiResult?.copy(candidateCount = mulaiCount)
        val summary = "m=$mulaiCount t=$tontonCount o=$otherCount [${notes.take(3).joinToString("; ")}]"
        return ScanResult(
            startButton = finalResult,
            skippedTontonCount = tontonCount,
            skippedOtherCount = otherCount,
            rawClusterCount = clusters.size,
            debugSummary = summary,
        )
    }

    private fun refinePillBounds(
        bitmap: Bitmap,
        cl: Cluster,
        pLeft: Int,
        pTop: Int,
        pRight: Int,
        pBottom: Int,
    ): Rect {
        val midY = (cl.y0 + cl.y1) / 2
        val midX = (cl.x0 + cl.x1) / 2
        val maxExpandX = max(16, (cl.x1 - cl.x0) / 3)
        val maxExpandY = max(10, (cl.y1 - cl.y0) / 2)

        var rx0 = cl.x0
        var steps = 0
        while (rx0 > pLeft && steps < maxExpandX && isTikTokRed(bitmap.getPixel(rx0 - 1, midY))) {
            rx0--; steps++
        }

        var rx1 = cl.x1
        steps = 0
        while (rx1 < pRight - 1 && steps < maxExpandX && isTikTokRed(bitmap.getPixel(rx1 + 1, midY))) {
            rx1++; steps++
        }

        var ry0 = cl.y0
        steps = 0
        while (ry0 > pTop && steps < maxExpandY && isTikTokRed(bitmap.getPixel(midX, ry0 - 1))) {
            ry0--; steps++
        }

        var ry1 = cl.y1
        steps = 0
        while (ry1 < pBottom - 1 && steps < maxExpandY && isTikTokRed(bitmap.getPixel(midX, ry1 + 1))) {
            ry1++; steps++
        }

        return Rect(rx0, ry0, rx1, ry1)
    }

    /**
     * Full-resolution (1px step) white-glyph classifier for "Mulai" vs "Tonton".
     */
    private fun classifyPillLabel(bitmap: Bitmap, pill: Rect): Pair<PillLabel, String> {
        val pw = pill.width().coerceAtLeast(1)
        val ph = pill.height().coerceAtLeast(1)
        val ix0 = (pill.left + (pw * 0.08f).roundToInt()).coerceIn(pill.left, pill.right)
        val ix1 = (pill.right - (pw * 0.08f).roundToInt()).coerceIn(ix0, pill.right)
        val iy0 = (pill.top + (ph * 0.14f).roundToInt()).coerceIn(pill.top, pill.bottom)
        val iy1 = (pill.bottom - (ph * 0.14f).roundToInt()).coerceIn(iy0, pill.bottom)

        val colW = (ix1 - ix0 + 1).coerceAtLeast(1)
        val rowH = (iy1 - iy0 + 1).coerceAtLeast(1)
        val colCounts = IntArray(colW)
        val rowCounts = IntArray(rowH)
        var totalWhite = 0

        for (y in iy0..iy1) {
            var rc = 0
            for (x in ix0..ix1) {
                if (isWhiteText(bitmap.getPixel(x, y))) {
                    rc++
                    colCounts[x - ix0]++
                    totalWhite++
                }
            }
            rowCounts[y - iy0] = rc
        }

        if (totalWhite < 24) return PillLabel.OTHER to "w=$totalWhite"

        // Ignore single stray JPEG compression pixels by requiring >= 2 white px per column/row
        var tx0 = -1
        var tx1 = -1
        for (i in colCounts.indices) {
            if (colCounts[i] >= 2) {
                if (tx0 == -1) tx0 = ix0 + i
                tx1 = ix0 + i
            }
        }
        var ty0 = -1
        var ty1 = -1
        for (i in rowCounts.indices) {
            if (rowCounts[i] >= 2) {
                if (ty0 == -1) ty0 = iy0 + i
                ty1 = iy0 + i
            }
        }

        if (tx0 == -1 || ty0 == -1) return PillLabel.OTHER to "thin"
        val tw = tx1 - tx0 + 1
        val th = ty1 - ty0 + 1
        if (tw < 8 || th < 6) return PillLabel.OTHER to "tiny=${tw}x${th}"

        val aspect = tw.toFloat() / th.toFloat()
        val widthRatio = tw.toFloat() / pw.toFloat()

        fun density(fx0: Float, fy0: Float, fx1: Float, fy1: Float): Float {
            val rx0 = (tx0 + tw * fx0).roundToInt().coerceIn(tx0, tx1)
            val rx1 = (tx0 + tw * fx1).roundToInt().coerceIn(rx0, tx1)
            val ry0 = (ty0 + th * fy0).roundToInt().coerceIn(ty0, ty1)
            val ry1 = (ty0 + th * fy1).roundToInt().coerceIn(ry0, ty1)
            var hit = 0
            var tot = 0
            for (yy in ry0..ry1) {
                for (xx in rx0..rx1) {
                    tot++
                    if (isWhiteText(bitmap.getPixel(xx, yy))) hit++
                }
            }
            return if (tot == 0) 0f else hit.toFloat() / tot.toFloat()
        }

        val farLeftLeg = density(0.00f, 0.45f, 0.05f, 0.90f) // 'M' leg ~0.75, 'T' ~0.00
        val topRightDot = density(0.89f, 0.00f, 1.00f, 0.28f) // 'i' dot ~0.27+, 'n' ~0.08
        val lAscender = density(0.61f, 0.05f, 0.73f, 0.28f) // 'l' stem ~0.38+, 'Tonton' gap ~0.09

        val aspStr = String.format("%.2f", aspect)
        val wrStr = String.format("%.2f", widthRatio)
        val flStr = String.format("%.2f", farLeftLeg)
        val trStr = String.format("%.2f", topRightDot)
        val lsStr = String.format("%.2f", lAscender)

        // Strictly reject "Tonton" (wide aspect/width OR empty far-left under 'T' bar + no 'i'/'l')
        if (aspect >= 3.65f || widthRatio >= 0.51f || (farLeftLeg < 0.15f && topRightDot < 0.16f)) {
            return PillLabel.TONTON to "T(a=$aspStr,w=$wrStr,L=$flStr)"
        }

        // Strongly confirm "Mulai" (compact aspect/width + at least 2 of 3 glyph anchors and non-zero M leg)
        var glyphScore = 0
        if (farLeftLeg >= 0.30f) glyphScore += 1
        if (topRightDot >= 0.18f) glyphScore += 1
        if (lAscender >= 0.22f) glyphScore += 1

        return if (aspect in 2.35f..3.60f && widthRatio in 0.30f..0.50f && farLeftLeg >= 0.20f && glyphScore >= 2) {
            PillLabel.MULAI to "M(a=$aspStr,w=$wrStr,L=$flStr,R=$trStr,l=$lsStr)"
        } else {
            PillLabel.OTHER to "O(a=$aspStr,w=$wrStr,L=$flStr,R=$trStr,l=$lsStr)"
        }
    }

    private fun isTikTokRed(pixel: Int): Boolean {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        return r >= 190 && g <= 115 && b in 30..160 && (r - g) >= 110
    }

    private fun isLightBg(pixel: Int): Boolean {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        return r >= 200 && g >= 200 && b >= 195
    }

    private fun isWhiteText(pixel: Int): Boolean {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        return r >= 195 && g >= 165 && b >= 165
    }
}
