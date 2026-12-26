package com.obito.autodraw

/**
 * Converts an outline mask into connected, thin pen paths.
 * Zhang-Suen thinning is applied only to OUTLINE mode; colour and tonal
 * modes retain their source-pixel coverage and exact palette routing.
 */
internal object VyroxSkeletonTracer {
    private val dx = intArrayOf(-1, 0, 1, 1, 1, 0, -1, -1)
    private val dy = intArrayOf(-1, -1, -1, 0, 1, 1, 1, 0)
    private const val MAX_PATHS = 450_000
    private const val MAX_POINTS_PER_PATH = 2048

    fun trace(source: BooleanArray, width: Int, height: Int): List<FloatArray> {
        require(width > 0 && height > 0 && source.size == width * height)
        val mask = source.copyOf()
        if (width >= 3 && height >= 3) thin(mask, width, height)
        val visited = IntArray(mask.size)
        val paths = ArrayList<FloatArray>()

        fun degree(index: Int): Int {
            val x = index % width
            val y = index / width
            var count = 0
            for (d in 0..7) {
                val nx = x + dx[d]
                val ny = y + dy[d]
                if (nx in 0 until width && ny in 0 until height && mask[ny * width + nx]) count++
            }
            return count
        }

        fun hasEdge(index: Int, direction: Int): Boolean =
            (visited[index] and (1 shl direction)) != 0

        fun markEdge(index: Int, direction: Int, next: Int) {
            visited[index] = visited[index] or (1 shl direction)
            val reverse = (direction + 4) and 7
            visited[next] = visited[next] or (1 shl reverse)
        }

        fun emit(indices: List<Int>) {
            if (paths.size >= MAX_PATHS) {
                throw IllegalStateException("Outline creates more than $MAX_PATHS connected paths; lower detail")
            }
            if (indices.isEmpty()) return
            val smooth = ArrayList<Pair<Float, Float>>(indices.size * 2)
            fun point(index: Int) =
                (index % width).toFloat() / width to (index / width).toFloat() / height
            if (indices.size <= 2) {
                indices.forEach { smooth.add(point(it)) }
            } else {
                smooth.add(point(indices.first()))
                for (i in 0 until indices.lastIndex) {
                    val a = point(indices[i])
                    val b = point(indices[i + 1])
                    smooth.add(0.75f * a.first + 0.25f * b.first to 0.75f * a.second + 0.25f * b.second)
                    smooth.add(0.25f * a.first + 0.75f * b.first to 0.25f * a.second + 0.75f * b.second)
                }
                smooth.add(point(indices.last()))
            }
            if (smooth.size <= MAX_POINTS_PER_PATH) {
                val values = FloatArray(smooth.size * 2)
                smooth.forEachIndexed { i, p -> values[i * 2] = p.first; values[i * 2 + 1] = p.second }
                paths.add(values)
            } else {
                var start = 0
                while (start < smooth.lastIndex) {
                    val end = minOf(start + MAX_POINTS_PER_PATH - 1, smooth.lastIndex)
                    val values = FloatArray((end - start + 1) * 2)
                    for (i in start..end) {
                        values[(i - start) * 2] = smooth[i].first
                        values[(i - start) * 2 + 1] = smooth[i].second
                    }
                    paths.add(values)
                    if (paths.size >= MAX_PATHS && end < smooth.lastIndex) {
                        throw IllegalStateException("Outline creates too many connected path segments")
                    }
                    start = end
                }
            }
        }

        fun walk(start: Int, firstDirection: Int) {
            val sx = start % width
            val sy = start / width
            val firstX = sx + dx[firstDirection]
            val firstY = sy + dy[firstDirection]
            if (firstX !in 0 until width || firstY !in 0 until height) return
            val first = firstY * width + firstX
            if (!mask[first] || hasEdge(start, firstDirection)) return
            val points = ArrayList<Int>()
            points.add(start)
            markEdge(start, firstDirection, first)
            var previous = start
            var current = first
            points.add(current)
            var guard = 0
            while (guard++ < mask.size) {
                if (degree(current) != 2) break
                val cx = current % width
                val cy = current / width
                var next = -1
                var nextDirection = -1
                for (d in 0..7) {
                    val nx = cx + dx[d]
                    val ny = cy + dy[d]
                    if (nx !in 0 until width || ny !in 0 until height) continue
                    val candidate = ny * width + nx
                    if (candidate != previous && mask[candidate] && !hasEdge(current, d)) {
                        next = candidate
                        nextDirection = d
                        break
                    }
                }
                if (next < 0) break
                markEdge(current, nextDirection, next)
                previous = current
                current = next
                points.add(current)
                if (current == start) break
            }
            emit(points)
        }

        // Start at endpoints and junctions so every branch is its own smooth pen path.
        for (index in mask.indices) {
            if (!mask[index]) continue
            val degree = degree(index)
            if (degree == 0) {
                emit(listOf(index))
            } else if (degree != 2) {
                for (d in 0..7) walk(index, d)
            }
        }
        // Remaining degree-two components are closed loops.
        for (index in mask.indices) {
            if (!mask[index]) continue
            val x = index % width
            val y = index / width
            for (d in 0..7) {
                val nx = x + dx[d]
                val ny = y + dy[d]
                if (nx !in 0 until width || ny !in 0 until height) continue
                val next = ny * width + nx
                if (mask[next] && !hasEdge(index, d)) walk(index, d)
            }
        }
        return paths
    }

    private fun thin(mask: BooleanArray, width: Int, height: Int) {
        val remove = BooleanArray(mask.size)
        var changed: Boolean
        do {
            changed = false
            for (pass in 0..1) {
                java.util.Arrays.fill(remove, false)
                for (y in 1 until height - 1) {
                    for (x in 1 until width - 1) {
                        val index = y * width + x
                        if (!mask[index]) continue
                        val p = booleanArrayOf(
                            mask[index - width], mask[index - width + 1],
                            mask[index + 1], mask[index + width + 1],
                            mask[index + width], mask[index + width - 1],
                            mask[index - 1], mask[index - width - 1]
                        )
                        var neighbors = 0
                        var transitions = 0
                        for (i in 0..7) {
                            if (p[i]) neighbors++
                            if (!p[i] && p[(i + 1) and 7]) transitions++
                        }
                        if (neighbors !in 2..6 || transitions != 1) continue
                        val p2 = p[0]; val p4 = p[2]; val p6 = p[4]; val p8 = p[6]
                        val removable = if (pass == 0) {
                            !(p2 && p4 && p6) && !(p4 && p6 && p8)
                        } else {
                            !(p2 && p4 && p8) && !(p2 && p6 && p8)
                        }
                        if (removable) remove[index] = true
                    }
                }
                for (i in remove.indices) {
                    if (remove[i]) { mask[i] = false; changed = true }
                }
            }
        } while (changed)
    }
}
