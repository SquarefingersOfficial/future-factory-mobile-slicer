package de.crysxd.pocketknife.feature.arrange

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 3D convex hull (quickhull). Only the hull's vertices are returned: they carry everything the plate logic needs (lowest point after a
 * rotation, footprint, bounding box) exactly, without keeping the mesh around.
 */
internal object ConvexHull3 {

    /** [points] = x y z triples. Returns the hull vertices as x y z triples (a subset of the input). */
    fun vertices(points: DoubleArray): DoubleArray {
        val n = points.size / 3
        if (n <= 4) return points.copyOf()
        val scale = extent(points)
        if (scale <= 0.0) return points.copyOf(3)
        val eps = scale * EPSILON
        val start = initialTetrahedron(points, n, eps) ?: return degenerate(points, n)
        return Hull(points, n, eps).also { it.build(start) }.vertices()
    }

    /**
     * Outward facing planes of the hull of [points] as nx ny nz d quadruples (unit normal, `n . x <= d` inside), or null when the points
     * have no volume. Used to discard points that lie inside a small polytope before the real hull.
     */
    fun planes(points: DoubleArray): DoubleArray? {
        val n = points.size / 3
        if (n < 4) return null
        val scale = extent(points)
        if (scale <= 0.0) return null
        val eps = scale * EPSILON
        val start = initialTetrahedron(points, n, eps) ?: return null
        return Hull(points, n, eps).also { it.build(start) }.planes()
    }

    /** Points closer than this (relative to the extent) to the hull are not kept: the hull contains every input within it. */
    private const val EPSILON = 2e-7

    private fun extent(p: DoubleArray): Double {
        var minX = Double.POSITIVE_INFINITY
        var minY = minX
        var minZ = minX
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = maxX
        var maxZ = maxX
        for (i in 0 until p.size / 3) {
            minX = minOf(minX, p[i * 3]); maxX = maxOf(maxX, p[i * 3])
            minY = minOf(minY, p[i * 3 + 1]); maxY = maxOf(maxY, p[i * 3 + 1])
            minZ = minOf(minZ, p[i * 3 + 2]); maxZ = maxOf(maxZ, p[i * 3 + 2])
        }
        return max(maxX - minX, max(maxY - minY, maxZ - minZ))
    }

    private fun initialTetrahedron(p: DoubleArray, n: Int, eps: Double): IntArray? {
        var a = 0
        var b = 0
        for (i in 0 until n) {
            if (p[i * 3] < p[a * 3]) a = i
            if (p[i * 3] > p[b * 3]) b = i
        }
        if (a == b) {
            // All x equal: use the y extremes.
            for (i in 0 until n) {
                if (p[i * 3 + 1] < p[a * 3 + 1]) a = i
                if (p[i * 3 + 1] > p[b * 3 + 1]) b = i
            }
        }
        if (a == b) return null
        var c = -1
        var best = eps
        for (i in 0 until n) {
            val d = distanceToLine(p, i, a, b)
            if (d > best) {
                best = d
                c = i
            }
        }
        if (c < 0) return null
        var d = -1
        best = eps
        val nx = cross(p, a, b, c)
        for (i in 0 until n) {
            val dist = abs((p[i * 3] - p[a * 3]) * nx[0] + (p[i * 3 + 1] - p[a * 3 + 1]) * nx[1] + (p[i * 3 + 2] - p[a * 3 + 2]) * nx[2]) / norm(nx)
            if (dist > best) {
                best = dist
                d = i
            }
        }
        if (d < 0) return null
        return intArrayOf(a, b, c, d)
    }

    private fun cross(p: DoubleArray, a: Int, b: Int, c: Int): DoubleArray {
        val ux = p[b * 3] - p[a * 3]
        val uy = p[b * 3 + 1] - p[a * 3 + 1]
        val uz = p[b * 3 + 2] - p[a * 3 + 2]
        val vx = p[c * 3] - p[a * 3]
        val vy = p[c * 3 + 1] - p[a * 3 + 1]
        val vz = p[c * 3 + 2] - p[a * 3 + 2]
        return doubleArrayOf(uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx)
    }

    private fun norm(v: DoubleArray) = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])

    private fun distanceToLine(p: DoubleArray, i: Int, a: Int, b: Int): Double {
        val abx = p[b * 3] - p[a * 3]
        val aby = p[b * 3 + 1] - p[a * 3 + 1]
        val abz = p[b * 3 + 2] - p[a * 3 + 2]
        val apx = p[i * 3] - p[a * 3]
        val apy = p[i * 3 + 1] - p[a * 3 + 1]
        val apz = p[i * 3 + 2] - p[a * 3 + 2]
        val cx = aby * apz - abz * apy
        val cy = abz * apx - abx * apz
        val cz = abx * apy - aby * apx
        return sqrt(cx * cx + cy * cy + cz * cz) / sqrt(abx * abx + aby * aby + abz * abz)
    }

    /**
     * A flat or linear point set has no volume: keep the points that are extreme along a fixed set of directions. The extents (what the
     * plate logic needs) stay within a fraction of a percent; nothing in the app produces such a mesh except broken files.
     */
    private fun degenerate(p: DoubleArray, n: Int): DoubleArray {
        val keep = LinkedHashSet<Int>()
        val directions = ArrayList<DoubleArray>()
        for (i in -1..1) for (j in -1..1) for (k in -1..1) if (i != 0 || j != 0 || k != 0) directions += doubleArrayOf(i.toDouble(), j.toDouble(), k.toDouble())
        for (d in directions) {
            var best = 0
            var bestValue = Double.NEGATIVE_INFINITY
            for (i in 0 until n) {
                val v = p[i * 3] * d[0] + p[i * 3 + 1] * d[1] + p[i * 3 + 2] * d[2]
                if (v > bestValue) {
                    bestValue = v
                    best = i
                }
            }
            keep += best
        }
        val out = DoubleArray(keep.size * 3)
        keep.forEachIndexed { index, i ->
            out[index * 3] = p[i * 3]
            out[index * 3 + 1] = p[i * 3 + 1]
            out[index * 3 + 2] = p[i * 3 + 2]
        }
        return out
    }

    /**
     * Quickhull with face adjacency and linked conflict lists: all state lives in primitive arrays indexed by face / point, dead faces are
     * recycled, so memory is proportional to the hull size and no object is allocated per face.
     */
    private class Hull(val p: DoubleArray, val n: Int, val eps: Double) {
        var count = 0
        var verts = IntArray(256 * 3)
        var nbr = IntArray(256 * 3)
        var plane = DoubleArray(256 * 4)
        var alive = BooleanArray(256)
        var head = IntArray(256)
        var mark = IntArray(256)
        val next = IntArray(n)
        val startFace = IntArray(n) { -1 }
        var free = IntArray(64)
        var freeSize = 0
        var pending = IntArray(256)
        var pendingSize = 0
        var visible = IntArray(64)
        var horizon = IntArray(64 * 3)
        var stamp = 0

        private fun grow(needed: Int) {
            if (needed <= alive.size) return
            val cap = maxOf(needed, alive.size + alive.size / 2)
            verts = verts.copyOf(cap * 3)
            nbr = nbr.copyOf(cap * 3)
            plane = plane.copyOf(cap * 4)
            alive = alive.copyOf(cap)
            head = head.copyOf(cap)
            mark = mark.copyOf(cap)
        }

        fun newFace(a: Int, b: Int, c: Int): Int {
            val id = if (freeSize > 0) free[--freeSize] else {
                grow(count + 1)
                count++
            }
            val ux = p[b * 3] - p[a * 3]
            val uy = p[b * 3 + 1] - p[a * 3 + 1]
            val uz = p[b * 3 + 2] - p[a * 3 + 2]
            val vx = p[c * 3] - p[a * 3]
            val vy = p[c * 3 + 1] - p[a * 3 + 1]
            val vz = p[c * 3 + 2] - p[a * 3 + 2]
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz).let { if (it == 0.0) 1.0 else it }
            nx /= len
            ny /= len
            nz /= len
            verts[id * 3] = a
            verts[id * 3 + 1] = b
            verts[id * 3 + 2] = c
            nbr[id * 3] = -1
            nbr[id * 3 + 1] = -1
            nbr[id * 3 + 2] = -1
            plane[id * 4] = nx
            plane[id * 4 + 1] = ny
            plane[id * 4 + 2] = nz
            plane[id * 4 + 3] = nx * p[a * 3] + ny * p[a * 3 + 1] + nz * p[a * 3 + 2]
            alive[id] = true
            head[id] = -1
            mark[id] = 0
            return id
        }

        fun distance(f: Int, i: Int) = plane[f * 4] * p[i * 3] + plane[f * 4 + 1] * p[i * 3 + 1] + plane[f * 4 + 2] * p[i * 3 + 2] - plane[f * 4 + 3]

        fun assign(f: Int, i: Int): Boolean {
            if (distance(f, i) <= eps) return false
            next[i] = head[f]
            head[f] = i
            return true
        }

        fun push(f: Int) {
            if (pendingSize == pending.size) pending = pending.copyOf(pendingSize * 2)
            pending[pendingSize++] = f
        }

        fun build(start: IntArray) {
            val a = start[0]
            val b = start[1]
            val c = start[2]
            val d = start[3]
            val ids = IntArray(4)
            val triples = arrayOf(intArrayOf(a, b, c, d), intArrayOf(a, b, d, c), intArrayOf(b, c, d, a), intArrayOf(c, a, d, b))
            for ((index, t) in triples.withIndex()) {
                var f = newFace(t[0], t[1], t[2])
                // Orient every face so that the remaining corner is behind it.
                if (distance(f, t[3]) > 0) {
                    // Reuse the id: rewrite as the flipped triangle.
                    free[freeSize++] = f
                    f = newFace(t[0], t[2], t[1])
                }
                ids[index] = f
            }
            // Link by matching edges.
            for (f in ids) for (e in 0..2) {
                val x = verts[f * 3 + e]
                val y = verts[f * 3 + (e + 1) % 3]
                for (g in ids) {
                    if (g == f) continue
                    for (k in 0..2) if (verts[g * 3 + k] == y && verts[g * 3 + (k + 1) % 3] == x) nbr[f * 3 + e] = g
                }
            }
            val isCorner = BooleanArray(n)
            start.forEach { isCorner[it] = true }
            for (i in 0 until n) {
                if (isCorner[i]) continue
                for (f in ids) if (assign(f, i)) break
            }
            for (f in ids) if (head[f] != -1) push(f)
            var guard = 0L
            val limit = n.toLong() * 4 + 100
            while (pendingSize > 0) {
                val f = pending[--pendingSize]
                if (!alive[f] || head[f] == -1) continue
                if (++guard > limit) break
                var farthest = head[f]
                var best = distance(f, farthest)
                var q = next[farthest]
                while (q != -1) {
                    val dist = distance(f, q)
                    if (dist > best) {
                        best = dist
                        farthest = q
                    }
                    q = next[q]
                }
                addPoint(f, farthest)
            }
        }

        fun addPoint(seed: Int, point: Int) {
            stamp++
            // Visible region: connected set of faces the point sees, found through the adjacency.
            var visibleSize = 0
            visible[visibleSize++] = seed
            mark[seed] = stamp
            var cursor = 0
            var horizonSize = 0
            while (cursor < visibleSize) {
                val f = visible[cursor++]
                for (e in 0..2) {
                    val g = nbr[f * 3 + e]
                    if (g < 0) continue
                    if (mark[g] == stamp) continue
                    if (alive[g] && distance(g, point) > eps) {
                        mark[g] = stamp
                        if (visibleSize == visible.size) visible = visible.copyOf(visibleSize * 2)
                        visible[visibleSize++] = g
                    }
                }
            }
            for (k in 0 until visibleSize) {
                val f = visible[k]
                for (e in 0..2) {
                    val g = nbr[f * 3 + e]
                    if (g >= 0 && mark[g] == stamp) continue
                    if (horizonSize * 3 + 3 > horizon.size) horizon = horizon.copyOf(horizon.size * 2)
                    horizon[horizonSize * 3] = verts[f * 3 + e]
                    horizon[horizonSize * 3 + 1] = verts[f * 3 + (e + 1) % 3]
                    horizon[horizonSize * 3 + 2] = g
                    horizonSize++
                }
            }
            val created = IntArray(horizonSize)
            for (h in 0 until horizonSize) {
                val a = horizon[h * 3]
                val b = horizon[h * 3 + 1]
                val g = horizon[h * 3 + 2]
                val nf = newFace(a, b, point)
                created[h] = nf
                startFace[a] = nf
                if (g >= 0) {
                    nbr[nf * 3] = g
                    for (k in 0..2) if (verts[g * 3 + k] == b && verts[g * 3 + (k + 1) % 3] == a) nbr[g * 3 + k] = nf
                }
            }
            for (h in 0 until horizonSize) {
                val nf = created[h]
                val s = startFace[horizon[h * 3 + 1]]
                if (s >= 0) {
                    nbr[nf * 3 + 1] = s
                    nbr[s * 3 + 2] = nf
                }
            }
            for (h in 0 until horizonSize) startFace[horizon[h * 3]] = -1
            // Reassign the points of the removed faces to the new ones.
            for (k in 0 until visibleSize) {
                val f = visible[k]
                var q = head[f]
                while (q != -1) {
                    val following = next[q]
                    if (q != point) for (nf in created) if (assign(nf, q)) break
                    q = following
                }
                head[f] = -1
                alive[f] = false
                if (freeSize == free.size) free = free.copyOf(freeSize * 2)
                free[freeSize++] = f
            }
            for (nf in created) if (head[nf] != -1) push(nf)
        }

        fun vertices(): DoubleArray {
            val used = BooleanArray(n)
            var total = 0
            for (f in 0 until count) if (alive[f]) for (k in 0..2) {
                val v = verts[f * 3 + k]
                if (!used[v]) {
                    used[v] = true
                    total++
                }
            }
            val out = DoubleArray(total * 3)
            var index = 0
            for (i in 0 until n) if (used[i]) {
                out[index * 3] = p[i * 3]
                out[index * 3 + 1] = p[i * 3 + 1]
                out[index * 3 + 2] = p[i * 3 + 2]
                index++
            }
            return out
        }

        fun planes(): DoubleArray {
            var total = 0
            for (f in 0 until count) if (alive[f]) total++
            val out = DoubleArray(total * 4)
            var index = 0
            for (f in 0 until count) if (alive[f]) {
                for (k in 0..3) out[index * 4 + k] = plane[f * 4 + k]
                index++
            }
            return out
        }
    }
}
