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
            fun x(index: Int) = (index % width).toFloat() / width
            fun y(index: Int) = (index / width).toFloat() / height
            val smoothPointCount = if (indices.size <= 2) indices.size else indices.size * 2
            val smooth = FloatArray(smoothPointCount * 2)
            if (indices.size <= 2) {
                indices.forEachIndexed { i, index ->
                    smooth[i * 2] = x(index)
                    smooth[i * 2 + 1] = y(index)
                }
            } else {
                smooth[0] = x(indices.first())
                smooth[1] = y(indices.first())
                var out = 2
                for (i in 0 until indices.lastIndex) {
                    val ax = x(indices[i]); val ay = y(indices[i])
                    val bx = x(indices[i + 1]); val by = y(indices[i + 1])
                    smooth[out++] = 0.75f * ax + 0.25f * bx
                    smooth[out++] = 0.75f * ay + 0.25f * by
                    smooth[out++] = 0.25f * ax + 0.75f * bx
                    smooth[out++] = 0.25f * ay + 0.75f * by
                }
                smooth[out++] = x(indices.last())
                smooth[out] = y(indices.last())
            }
            var startPoint = 0
            while (startPoint < smoothPointCount) {
                val endPoint = minOf(startPoint + MAX_POINTS_PER_PATH, smoothPointCount)
                val values = smooth.copyOfRange(startPoint * 2, endPoint * 2)
                paths.add(values)
                if (paths.size >= MAX_PATHS && endPoint < smoothPointCount) {
                    throw IllegalStateException("Outline creates too many connected path segments")
                }
                if (endPoint == smoothPointCount) break
                startPoint = endPoint - 1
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
                        // Read the eight neighbours without allocating a temporary
                        // BooleanArray for every foreground pixel in every thinning pass.
                        val p2 = mask[index - width]
                        val p3 = mask[index - width + 1]
                        val p4 = mask[index + 1]
                        val p5 = mask[index + width + 1]
                        val p6 = mask[index + width]
                        val p7 = mask[index + width - 1]
                        val p8 = mask[index - 1]
                        val p9 = mask[index - width - 1]
                        val neighbors = (if (p2) 1 else 0) + (if (p3) 1 else 0) +
                            (if (p4) 1 else 0) + (if (p5) 1 else 0) +
                            (if (p6) 1 else 0) + (if (p7) 1 else 0) +
                            (if (p8) 1 else 0) + (if (p9) 1 else 0)
                        val transitions = (if (!p2 && p3) 1 else 0) +
                            (if (!p3 && p4) 1 else 0) + (if (!p4 && p5) 1 else 0) +
                            (if (!p5 && p6) 1 else 0) + (if (!p6 && p7) 1 else 0) +
                            (if (!p7 && p8) 1 else 0) + (if (!p8 && p9) 1 else 0) +
                            (if (!p9 && p2) 1 else 0)
                        if (neighbors !in 2..6 || transitions != 1) continue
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
