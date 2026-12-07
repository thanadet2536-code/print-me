// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.render

import java.util.PriorityQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal fun isCardQuadrilateral(corners: List<CardPoint>): Boolean {
    if (corners.size != 4 || corners.any { it.x !in 0f..1f || it.y !in 0f..1f }) return false
    // The clockwise turns also reject crossing edges and concave or collapsed crops.
    return corners.indices.all { i ->
        turn(corners[i], corners[(i + 1) % 4], corners[(i + 2) % 4]) > 0.0004f
    } && twiceArea(corners) > 0.005f
}

internal object IdCardBoundaryDetector {
    private const val ANGLE_BINS = 90
    private const val VOTE_RADIUS = 13
    private const val MIN_GRADIENT = 12
    private const val MAX_LINES = 52
    private const val MAX_CANDIDATES = 180
    private val cosines = FloatArray(ANGLE_BINS) { cos(it * PI / ANGLE_BINS).toFloat() }
    private val sines = FloatArray(ANGLE_BINS) { sin(it * PI / ANGLE_BINS).toFloat() }

    private data class Edges(val magnitude: IntArray, val angle: IntArray)
    private data class Line(val angle: Int, val distance: Int, val votes: Int)
    private data class OppositeSides(val first: Line, val second: Line)
    private data class Candidate(val corners: List<CardPoint>, val priority: Float)

    fun detect(pixels: IntArray, width: Int, height: Int): List<CardPoint>? {
        if (width < 32 || height < 32) return null
        val edges = gradients(smooth(pixels, width, height), width, height)
        val center = CardPoint((width - 1) / 2f, (height - 1) / 2f)
        val lines = findLines(edges, width, height, center)
        val pairs = oppositeSides(lines, minOf(width, height) * 0.15f)
        val candidates = PriorityQueue<Candidate>(compareBy { it.priority })
        for (i in pairs.indices) {
            val first = pairs[i]
            for (j in i + 1 until pairs.size) {
                val second = pairs[j]
                if (angleDistance(first.first.angle, second.first.angle) < 26 ||
                    angleDistance(first.second.angle, second.second.angle) < 26
                ) continue

                val a = intersect(first.first, second.first, center) ?: continue
                val b = intersect(first.first, second.second, center) ?: continue
                val c = intersect(first.second, second.second, center) ?: continue
                val d = intersect(first.second, second.first, center) ?: continue
                if (!isNearFrame(a, width, height) || !isNearFrame(b, width, height) ||
                    !isNearFrame(c, width, height) || !isNearFrame(d, width, height)
                ) continue

                val corners = if (turn(a, b, c) > 0f) listOf(a, b, c, d) else listOf(a, d, c, b)
                if (corners.indices.any { k -> turn(corners[k], corners[(k + 1) % 4], corners[(k + 2) % 4]) <= 0f }) continue
                val area = twiceArea(corners) / (2f * width * height)
                if (area !in 0.09f..0.89f) continue
                val ab = distance(a, b)
                val bc = distance(b, c)
                val cd = distance(c, d)
                val da = distance(d, a)
                if (!similarLengths(ab, cd) || !similarLengths(bc, da)) continue
                val aspect = maxOf(ab + cd, bc + da) / minOf(ab + cd, bc + da)
                if (aspect !in 1.19f..2.35f) continue
                val strength = (first.first.votes + first.second.votes + second.first.votes + second.second.votes) / 35000f
                val priority = strength * (0.65f + area) / (1f + abs(aspect - 1.585f))
                if (candidates.size < MAX_CANDIDATES || priority > (candidates.peek()?.priority ?: 0f)) {
                    if (candidates.size >= MAX_CANDIDATES) candidates.poll()
                    candidates.add(Candidate(corners, priority))
                }
            }
        }

        var bestScore = 0f
        var result: List<CardPoint>? = null
        for (candidate in candidates) {
            val corners = candidate.corners
            val support = FloatArray(4) { i -> edgeSupport(edges, width, height, corners[i], corners[(i + 1) % 4]) }
            val weakest = support.min()
            val average = support.average().toFloat()
            if (weakest < 0.42f || average < 0.60f) continue

            // Reject intersections of shadows or artwork where several edges continue past a corner.
            var continuingEdges = 0
            for (i in corners.indices) {
                val from = corners[i]
                val to = corners[(i + 1) % 4]
                if (edgeSupport(edges, width, height, from, to, -0.20f, -0.04f) > 0.57f) continuingEdges++
                if (edgeSupport(edges, width, height, from, to, 1.04f, 1.20f) > 0.57f) continuingEdges++
            }
            if (continuingEdges >= 3) continue
            val lineConfidence = candidate.priority / (candidate.priority + 1f)
            val score = weakest * 0.38f + average * 0.52f + 0.1f * lineConfidence - 0.055f * continuingEdges
            if (score <= bestScore) continue

            bestScore = score
            // A partly visible card can outrank smaller false crops. Only return corners in the photo.
            if (corners.any { !isInsideFrame(it, width, height) }) {
                result = null
                continue
            }
            val start = corners.indices.minBy { corners[it].x + corners[it].y }
            result = List(4) { i ->
                val point = corners[(start + i) % 4]
                CardPoint((point.x + 0.5f) / width, (point.y + 0.5f) / height)
            }
        }
        return result?.takeIf(::isCardQuadrilateral)
    }

    private fun smooth(pixels: IntArray, width: Int, height: Int): IntArray {
        val filtered = pixels.copyOf()
        val redAndBlue = 0x00ff00ff
        val green = 0x0000ff00
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val above = pixels[i - width]
                val left = pixels[i - 1]
                val right = pixels[i + 1]
                val below = pixels[i + width]
                val center = pixels[i]
                // Red and blue fit in separate 16-bit lanes during the weighted sum.
                val redBlueSum = (above and redAndBlue) + (left and redAndBlue) + (right and redAndBlue) +
                    (below and redAndBlue) + 4 * (center and redAndBlue)
                val greenSum = (above and green) + (left and green) + (right and green) +
                    (below and green) + 4 * (center and green)
                filtered[i] = ((redBlueSum shr 3) and redAndBlue) or ((greenSum shr 3) and green)
            }
        }
        return filtered
    }

    private fun gradients(pixels: IntArray, width: Int, height: Int): Edges {
        val magnitude = IntArray(pixels.size)
        val angle = IntArray(pixels.size)
        val suppressBy = IntArray(pixels.size)
        val channels = intArrayOf(16, 8, 0)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                var dx = 0
                var dy = 0
                var strongest = 0
                for (shift in channels) {
                    // Sobel derivatives from the strongest color channel retain boundaries of equal luminance.
                    val left = (pixels[i - width - 1] shr shift and 255) + 2 * (pixels[i - 1] shr shift and 255) +
                        (pixels[i + width - 1] shr shift and 255)
                    val right = (pixels[i - width + 1] shr shift and 255) + 2 * (pixels[i + 1] shr shift and 255) +
                        (pixels[i + width + 1] shr shift and 255)
                    val top = (pixels[i - width - 1] shr shift and 255) + 2 * (pixels[i - width] shr shift and 255) +
                        (pixels[i - width + 1] shr shift and 255)
                    val bottom = (pixels[i + width - 1] shr shift and 255) + 2 * (pixels[i + width] shr shift and 255) +
                        (pixels[i + width + 1] shr shift and 255)
                    val strength = abs(right - left) + abs(bottom - top)
                    if (strength > strongest) {
                        strongest = strength
                        dx = right - left
                        dy = bottom - top
                    }
                }
                if (strongest < MIN_GRADIENT * 4) continue
                magnitude[i] = strongest / 4
                val bin = (atan2(dy.toDouble(), dx.toDouble()) * ANGLE_BINS / PI).roundToInt()
                angle[i] = (bin + ANGLE_BINS) % ANGLE_BINS
                suppressBy[i] = when {
                    abs(dx) > 2 * abs(dy) -> 1
                    abs(dy) > 2 * abs(dx) -> width
                    dx * dy > 0 -> width + 1
                    else -> width - 1
                }
            }
        }
        val peaks = IntArray(pixels.size)
        for (i in magnitude.indices) {
            val offset = suppressBy[i]
            if (offset != 0 && magnitude[i] > magnitude[i - offset] && magnitude[i] >= magnitude[i + offset]) {
                peaks[i] = magnitude[i]
            }
        }
        return Edges(peaks, angle)
    }

    private fun findLines(edges: Edges, width: Int, height: Int, center: CardPoint): List<Line> {
        val radius = hypot(center.x, center.y).roundToInt() + 1
        val bins = radius * 2 + 1
        val accumulator = IntArray(ANGLE_BINS * bins)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val strength = edges.magnitude[i].coerceAtMost(75)
                if (strength == 0) continue
                for (delta in -VOTE_RADIUS..VOTE_RADIUS) {
                    val angle = (edges.angle[i] + delta + ANGLE_BINS) % ANGLE_BINS
                    val distance = ((x - center.x) * cosines[angle] + (y - center.y) * sines[angle]).roundToInt()
                    accumulator[angle * bins + distance + radius] += strength * (VOTE_RADIUS + 1 - abs(delta))
                }
            }
        }
        val peaks = mutableListOf<Line>()
        val minimumVotes = maxOf(width, height) * 2
        for (angle in 0 until ANGLE_BINS) {
            for (distance in -radius + 1 until radius) {
                val index = angle * bins + distance + radius
                val votes = accumulator[index]
                if (votes >= minimumVotes && votes > accumulator[index - 1] && votes >= accumulator[index + 1]) {
                    peaks.add(Line(angle, distance, votes))
                }
            }
        }
        val lines = mutableListOf<Line>()
        for (peak in peaks.sortedByDescending { it.votes }) {
            if (lines.any { angleDistance(it.angle, peak.angle) <= 3 && lineSeparation(it, peak) <= 5 }) continue
            lines.add(peak)
            if (lines.size >= MAX_LINES) break
        }
        return lines
    }

    private fun oppositeSides(lines: List<Line>, minimumSeparation: Float): List<OppositeSides> = buildList {
        for (i in lines.indices) {
            for (j in i + 1 until lines.size) {
                val first = lines[i]
                val second = lines[j]
                if (angleDistance(first.angle, second.angle) <= 16 && lineSeparation(first, second) >= minimumSeparation) {
                    add(OppositeSides(first, second))
                }
            }
        }
    }

    private fun intersect(first: Line, second: Line, center: CardPoint): CardPoint? {
        val a = cosines[first.angle]
        val b = sines[first.angle]
        val c = cosines[second.angle]
        val d = sines[second.angle]
        val determinant = a * d - b * c
        if (abs(determinant) < 0.5f) return null
        return CardPoint(
            (first.distance * d - second.distance * b) / determinant + center.x,
            (second.distance * a - first.distance * c) / determinant + center.y,
        )
    }

    private fun edgeSupport(
        edges: Edges,
        width: Int,
        height: Int,
        first: CardPoint,
        second: CardPoint,
        // The middle of each side avoids a physical card's rounded corners.
        start: Float = 0.08f,
        end: Float = 0.92f,
    ): Float {
        val dx = second.x - first.x
        val dy = second.y - first.y
        val length = hypot(dx, dy)
        val nx = dy / length
        val ny = -dx / length
        val normal = ((atan2(ny.toDouble(), nx.toDouble()) * ANGLE_BINS / PI).roundToInt() + ANGLE_BINS) % ANGLE_BINS
        val samples = (length * (end - start) / 3f).roundToInt().coerceIn(6, 72)
        var sum = 0f
        var visible = 0
        for (j in 0 until samples) {
            val fraction = start + (end - start) * (j + 0.5f) / samples
            val x = first.x + dx * fraction
            val y = first.y + dy * fraction
            if (x < 1f || y < 1f || x >= width - 1 || y >= height - 1) continue
            visible++
            var strength = 0
            for (offset in -3..3) {
                val sx = (x + nx * offset).roundToInt()
                val sy = (y + ny * offset).roundToInt()
                if (sx !in 1 until width - 1 || sy !in 1 until height - 1) continue
                val i = sy * width + sx
                if (edges.magnitude[i] > strength && angleDistance(edges.angle[i], normal) <= 12) {
                    strength = edges.magnitude[i]
                }
            }
            if (strength > 0) sum += 0.55f + 0.45f * (strength / 53f).coerceAtMost(1f)
        }
        return if (visible >= samples * 0.70f) sum / visible else 0f
    }

    private fun angleDistance(first: Int, second: Int): Int {
        val difference = abs(first - second)
        return minOf(difference, ANGLE_BINS - difference)
    }

    private fun lineSeparation(first: Line, second: Line): Int =
        if (abs(first.angle - second.angle) > ANGLE_BINS / 2) abs(first.distance + second.distance)
        else abs(first.distance - second.distance)

    private fun isNearFrame(point: CardPoint, width: Int, height: Int): Boolean =
        point.x in -width * 0.2f..width * 1.2f && point.y in -height * 0.2f..height * 1.2f

    private fun isInsideFrame(point: CardPoint, width: Int, height: Int): Boolean =
        point.x in 1.5f..width - 1.5f && point.y in 1.5f..height - 1.5f

    private fun similarLengths(first: Float, second: Float): Boolean = maxOf(first, second) <= 2.3f * minOf(first, second)

    private fun distance(first: CardPoint, second: CardPoint): Float = hypot(second.x - first.x, second.y - first.y)
}

private fun twiceArea(corners: List<CardPoint>): Float = corners.indices.fold(0f) { area, i ->
    val current = corners[i]
    val next = corners[(i + 1) % 4]
    area + current.x * next.y - current.y * next.x
}

private fun turn(first: CardPoint, middle: CardPoint, last: CardPoint): Float =
    (middle.x - first.x) * (last.y - middle.y) - (middle.y - first.y) * (last.x - middle.x)
