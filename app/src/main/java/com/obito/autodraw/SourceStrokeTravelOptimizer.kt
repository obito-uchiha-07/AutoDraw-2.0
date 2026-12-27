package com.obito.autodraw

import kotlin.math.abs

/**
 * Port of AutoDraw's two-tier stroke ordering strategy.
 *
 * It changes travel order only: every input stroke and every pixel coordinate
 * are retained. Small groups use nearest-endpoint ordering; large groups use
 * alternating spatial bands to keep planning bounded on mobile devices.
 */
internal object SourceStrokeTravelOptimizer {
    fun optimize(strokes: List<VyroxStroke>): List<VyroxStroke> {
        if (strokes.size < 3) return strokes
        return if (strokes.size <= 1200) nearestNeighbor(strokes) else boustrophedon(strokes)
    }

    /** Keep palette changes grouped while optimizing pen travel inside each colour. */
    fun optimizeConsecutiveColors(strokes: MutableList<VyroxStroke>) {
        var start = 0
        while (start < strokes.size) {
            val color = strokes[start].color
            var end = start + 1
            while (end < strokes.size && strokes[end].color == color) end++
            if (end - start > 2) {
                val optimized = optimize(strokes.subList(start, end).toList())
                for (index in optimized.indices) strokes[start + index] = optimized[index]
            }
            start = end
        }
    }

    private data class Point(val x: Float, val y: Float)

    private fun first(stroke: VyroxStroke): Point =
        if (stroke.pathPoints.size >= 4) Point(stroke.pathPoints[0], stroke.pathPoints[1])
        else Point(stroke.x1, stroke.y)

    private fun last(stroke: VyroxStroke): Point =
        if (stroke.pathPoints.size >= 4) {
            val p = stroke.pathPoints
            Point(p[p.size - 2], p[p.size - 1])
        } else Point(stroke.x2, stroke.y2)

    private fun distance(a: Point, b: Point): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return dx * dx + dy * dy
    }

    private fun reversed(stroke: VyroxStroke): VyroxStroke {
        val path = stroke.pathPoints
        if (path.size < 4) {
            return stroke.copy(x1 = stroke.x2, y = stroke.y2, x2 = stroke.x1, y2 = stroke.y)
        }
        val reverse = FloatArray(path.size)
        var source = path.size - 2
        var target = 0
        while (source >= 0) {
            reverse[target] = path[source]
            reverse[target + 1] = path[source + 1]
            source -= 2
            target += 2
        }
        return stroke.copy(
            x1 = reverse[0],
            y = reverse[1],
            x2 = reverse[reverse.size - 2],
            y2 = reverse[reverse.size - 1],
            pathPoints = reverse
        )
    }

    private fun nearestNeighbor(input: List<VyroxStroke>): List<VyroxStroke> {
        val visited = BooleanArray(input.size)
        val result = ArrayList<VyroxStroke>(input.size)
        var startIndex = 0
        var bestOrigin = Float.POSITIVE_INFINITY
        for (index in input.indices) {
            val p = first(input[index])
            val score = p.x * p.x + p.y * p.y
            if (score < bestOrigin) {
                bestOrigin = score
                startIndex = index
            }
        }

        var current = input[startIndex]
        visited[startIndex] = true
        result += current
        var endpoint = last(current)

        repeat(input.size - 1) {
            var bestIndex = -1
            var bestDistance = Float.POSITIVE_INFINITY
            var reverseCandidate = false
            for (index in input.indices) {
                if (visited[index]) continue
                val candidate = input[index]
                val dStart = distance(endpoint, first(candidate))
                val dEnd = distance(endpoint, last(candidate))
                val candidateDistance = minOf(dStart, dEnd)
                if (candidateDistance < bestDistance) {
                    bestDistance = candidateDistance
                    bestIndex = index
                    reverseCandidate = dEnd < dStart
                }
            }
            if (bestIndex >= 0) {
                visited[bestIndex] = true
                current = if (reverseCandidate) reversed(input[bestIndex]) else input[bestIndex]
                result += current
                endpoint = last(current)
            }
        }
        return result
    }

    private fun boustrophedon(input: List<VyroxStroke>): List<VyroxStroke> {
        if (input.size < 3) return input
        val ordered = input.withIndex().sortedWith(
            compareBy<IndexedValue<VyroxStroke>> { (first(it.value).y + last(it.value).y) * 0.5f }
                .thenBy { minOf(first(it.value).x, last(it.value).x) }
        )
        val minY = ordered.first().value.let { (first(it).y + last(it).y) * 0.5f }
        val maxY = ordered.last().value.let { (first(it).y + last(it).y) * 0.5f }
        val bandHeight = ((maxY - minY) / 40f).coerceIn(0.0125f, 0.05f)
        val bandCount = (((maxY - minY) / bandHeight).toInt() + 1).coerceAtLeast(1)
        val bands = Array(bandCount) { ArrayList<IndexedValue<VyroxStroke>>() }
        for (entry in ordered) {
            val y = (first(entry.value).y + last(entry.value).y) * 0.5f
            val band = (((y - minY) / bandHeight).toInt()).coerceIn(0, bandCount - 1)
            bands[band] += entry
        }
        val result = ArrayList<VyroxStroke>(input.size)
        for (bandIndex in bands.indices) {
            val band = bands[bandIndex]
            band.sortBy { minOf(first(it.value).x, last(it.value).x) }
            if (bandIndex % 2 == 1) band.reverse()
            band.forEach { result += it.value }
        }
        return result
    }
}
