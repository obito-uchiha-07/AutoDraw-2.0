package com.obito.autodraw

/**
 * Port of the supplied AutoDraw source's two-tier path ordering strategy.
 * It changes only stroke order and direction; geometry, colour and coverage stay intact.
 */
internal object SourceStrokeTravelOptimizer {
    fun optimizeInPlace(strokes: MutableList<VyroxStroke>) {
        optimizeRange(strokes, 0, strokes.size)
    }

    /** Preserve manual pen-change grouping and optimize travel within each colour run. */
    fun optimizeConsecutiveColors(strokes: MutableList<VyroxStroke>) {
        var start = 0
        while (start < strokes.size) {
            val color = strokes[start].color
            var end = start + 1
            while (end < strokes.size && strokes[end].color == color) end++
            optimizeRange(strokes, start, end)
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

    private fun distanceSquared(a: Point, b: Point): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return dx * dx + dy * dy
    }

    private fun reverse(stroke: VyroxStroke): VyroxStroke {
        val path = stroke.pathPoints
        if (path.size < 4) {
            return stroke.copy(x1 = stroke.x2, y = stroke.y2, x2 = stroke.x1, y2 = stroke.y)
        }
        val reversed = FloatArray(path.size)
        var source = path.size - 2
        var target = 0
        while (source >= 0) {
            reversed[target] = path[source]
            reversed[target + 1] = path[source + 1]
            source -= 2
            target += 2
        }
        return stroke.copy(
            x1 = reversed[0], y = reversed[1],
            x2 = reversed[reversed.size - 2], y2 = reversed[reversed.size - 1],
            pathPoints = reversed
        )
    }

    private fun optimizeRange(strokes: MutableList<VyroxStroke>, start: Int, end: Int) {
        val count = end - start
        if (count < 3) return
        if (count <= 1200) {
            val ordered = nearestNeighbor(strokes.subList(start, end))
            for (i in ordered.indices) strokes[start + i] = ordered[i]
        } else {
            boustrophedon(strokes.subList(start, end))
        }
    }

    /** Nearest endpoint first, reversing a candidate path when its far end is closer. */
    private fun nearestNeighbor(input: List<VyroxStroke>): List<VyroxStroke> {
        val visited = BooleanArray(input.size)
        val result = ArrayList<VyroxStroke>(input.size)
        var startIndex = 0
        var bestOrigin = Float.POSITIVE_INFINITY
        for (index in input.indices) {
            val point = first(input[index])
            val score = point.x * point.x + point.y * point.y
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
                val fromStart = distanceSquared(endpoint, first(candidate))
                val fromEnd = distanceSquared(endpoint, last(candidate))
                val candidateDistance = minOf(fromStart, fromEnd)
                if (candidateDistance < bestDistance) {
                    bestDistance = candidateDistance
                    bestIndex = index
                    reverseCandidate = fromEnd < fromStart
                }
            }
            if (bestIndex >= 0) {
                visited[bestIndex] = true
                current = if (reverseCandidate) reverse(input[bestIndex]) else input[bestIndex]
                result += current
                endpoint = last(current)
            }
        }
        return result
    }

    /** O(n log n) spatial snake ordering for large plans; sorts the supplied range in place. */
    private fun boustrophedon(range: MutableList<VyroxStroke>) {
        if (range.size < 3) return
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (stroke in range) {
            val y = (first(stroke).y + last(stroke).y) * 0.5f
            minY = minOf(minY, y)
            maxY = maxOf(maxY, y)
        }
        val bandHeight = ((maxY - minY) / 40f).coerceIn(0.0125f, 0.05f)
        fun band(stroke: VyroxStroke): Int =
            (((((first(stroke).y + last(stroke).y) * 0.5f) - minY) / bandHeight).toInt())
        fun left(stroke: VyroxStroke): Float = minOf(first(stroke).x, last(stroke).x)
        range.sortWith { a, b ->
            val bandA = band(a)
            val bandB = band(b)
            if (bandA != bandB) bandA.compareTo(bandB)
            else if (bandA % 2 == 0) left(a).compareTo(left(b))
            else left(b).compareTo(left(a))
        }

        // Match each spatial band's travel direction, not just its sort order.
        // Reversing a path changes only its traversal direction; no geometry or
        // pixel coverage is removed. This is the large-plan snake behavior used
        // by the source PathOptimizer.
        for (index in range.indices) {
            val stroke = range[index]
            val start = first(stroke)
            val end = last(stroke)
            val leftToRight = band(stroke) % 2 == 0
            val shouldReverse = if (leftToRight) end.x < start.x else end.x > start.x
            if (shouldReverse) range[index] = reverse(stroke)
        }
    }
}
