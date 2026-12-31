package de.crysxd.pocketknife.feature.arrange

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.model.StlReader
import kotlin.math.sqrt
import kotlin.time.TimeSource

/**
 * Convex hull vertices of a mesh in the mesh's own coordinates (the STL as stored). [triangles] = triangle count of the mesh. The hull
 * stands in for the mesh in every plate calculation (drop to bed, footprint, fit checks, arrange input); the canvas and the engine
 * read the real mesh.
 */
class MeshHull(
    /** x y z triples. */
    val vertices: DoubleArray,
    val triangles: Long,
) {
    val count: Int get() = vertices.size / 3

    /** Axis aligned bounds of the mesh in its own coordinates: minX, minY, minZ, maxX, maxY, maxZ. */
    val bounds: DoubleArray by lazy {
        val b = doubleArrayOf(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY)
        for (i in 0 until count) {
            for (k in 0..2) {
                val v = vertices[i * 3 + k]
                if (v < b[k]) b[k] = v
                if (v > b[k + 3]) b[k + 3] = v
            }
        }
        b
    }

    companion object {
        private const val CHUNK = 100_000
        private const val MAGIC = "pkhull1"

        /** Derived file next to the mesh (`objects/<id>.stl` -> `objects/<id>.hull`); regenerated when missing. */
        fun hullPath(meshPath: String): String = meshPath.removeSuffix(".stl") + ".hull"

        /**
         * Reads the mesh once. Every vertex is first tested against a small polytope (hull of the extreme points along 26 directions seen so
         * far): a point inside it cannot be a hull vertex and is dropped. Only the rest is kept (deduplicated, as floats), so memory stays
         * bounded for big meshes whatever the triangle count. The hull of the survivors is the hull of the mesh. Blocking.
         */
        fun compute(meshPath: String): MeshHull {
            val started = TimeSource.Monotonic.markNow()
            val keep = PointSet()
            var planes: DoubleArray? = null
            var vertexCount = 0L
            var limit = MAX_KEPT
            var extremes = DoubleArray(0)
            StlReader.readVertices(path = meshPath, chunkVertices = CHUNK) { chunk, count ->
                vertexCount += count
                val current = planes
                val before = keep.size
                for (i in 0 until count) {
                    val x = chunk[i * 3]
                    val y = chunk[i * 3 + 1]
                    val z = chunk[i * 3 + 2]
                    if (current != null && inside(current, x.toDouble(), y.toDouble(), z.toDouble())) continue
                    keep.add(x, y, z)
                }
                // New polytope from the old extremes and every point that survived this chunk.
                val candidates = DoubleArray(extremes.size + (keep.size - before) * 3)
                extremes.copyInto(candidates)
                for (i in before until keep.size) {
                    candidates[extremes.size + (i - before) * 3] = keep.x(i)
                    candidates[extremes.size + (i - before) * 3 + 1] = keep.y(i)
                    candidates[extremes.size + (i - before) * 3 + 2] = keep.z(i)
                }
                if (candidates.isNotEmpty()) {
                    extremes = extremePoints(candidates)
                    planes = ConvexHull3.planes(extremes) ?: planes
                }
                if (keep.size > limit) {
                    // Compact to the hull of the survivors; when that barely helps (a smooth convex mesh) wait for twice as many next time.
                    val hull = ConvexHull3.vertices(keep.toDoubles())
                    keep.clear()
                    for (i in 0 until hull.size / 3) keep.add(hull[i * 3].toFloat(), hull[i * 3 + 1].toFloat(), hull[i * 3 + 2].toFloat())
                    limit = maxOf(MAX_KEPT, keep.size * 2)
                }
            }
            val triangles = vertexCount / 3
            val survivors = keep.size
            val hull = ConvexHull3.vertices(keep.toDoubles())
            check(hull.isNotEmpty()) { "empty mesh $meshPath" }
            Napier.i(tag = "MeshHull", message = "PK_HULL $triangles triangles, $survivors survivors, ${hull.size / 3} hull vertices, ${started.elapsedNow().inWholeMilliseconds} ms")
            return MeshHull(vertices = hull, triangles = triangles)
        }

        private val DIRECTIONS: Array<DoubleArray> = buildList {
            for (i in -1..1) for (j in -1..1) for (k in -1..1) if (i != 0 || j != 0 || k != 0) {
                val len = sqrt((i * i + j * j + k * k).toDouble())
                add(doubleArrayOf(i / len, j / len, k / len))
            }
        }.toTypedArray()

        /** The points of [points] (x y z triples) that are extreme along one of the fixed directions. */
        private fun extremePoints(points: DoubleArray): DoubleArray {
            val n = points.size / 3
            val best = IntArray(DIRECTIONS.size)
            val bestValue = DoubleArray(DIRECTIONS.size) { Double.NEGATIVE_INFINITY }
            for (i in 0 until n) {
                val x = points[i * 3]
                val y = points[i * 3 + 1]
                val z = points[i * 3 + 2]
                for (d in DIRECTIONS.indices) {
                    val dir = DIRECTIONS[d]
                    val v = x * dir[0] + y * dir[1] + z * dir[2]
                    if (v > bestValue[d]) {
                        bestValue[d] = v
                        best[d] = i
                    }
                }
            }
            val unique = best.distinct()
            val out = DoubleArray(unique.size * 3)
            unique.forEachIndexed { index, i ->
                out[index * 3] = points[i * 3]
                out[index * 3 + 1] = points[i * 3 + 1]
                out[index * 3 + 2] = points[i * 3 + 2]
            }
            return out
        }

        /** True when the point is inside (or on) every plane: it lies in the polytope and cannot change the hull. */
        private fun inside(planes: DoubleArray, x: Double, y: Double, z: Double): Boolean {
            var i = 0
            while (i < planes.size) {
                if (planes[i] * x + planes[i + 1] * y + planes[i + 2] * z > planes[i + 3]) return false
                i += 4
            }
            return true
        }

        private const val MAX_KEPT = 300_000

        /** Growing set of float points (exact duplicates dropped; STL repeats every vertex about six times). */
        private class PointSet {
            private var data = FloatArray(3 * 1024)
            private var table = IntArray(4096) { -1 }
            var size = 0
                private set

            fun x(i: Int) = data[i * 3].toDouble()
            fun y(i: Int) = data[i * 3 + 1].toDouble()
            fun z(i: Int) = data[i * 3 + 2].toDouble()

            fun clear() {
                size = 0
                table.fill(-1)
            }

            private fun hash(x: Float, y: Float, z: Float): Int {
                var h = x.toRawBits() * -1640531535 + y.toRawBits()
                h = h * -1640531535 + z.toRawBits()
                h = h xor (h ushr 15)
                return h * -2048144789
            }

            fun add(x: Float, y: Float, z: Float) {
                var slot = hash(x, y, z) and (table.size - 1)
                while (true) {
                    val index = table[slot]
                    if (index < 0) break
                    if (data[index * 3] == x && data[index * 3 + 1] == y && data[index * 3 + 2] == z) return
                    slot = (slot + 1) and (table.size - 1)
                }
                if (size * 3 + 3 > data.size) data = data.copyOf(data.size + data.size / 2)
                data[size * 3] = x
                data[size * 3 + 1] = y
                data[size * 3 + 2] = z
                table[slot] = size++
                if (size * 2 > table.size) rehash()
            }

            private fun rehash() {
                table = IntArray(table.size * 2) { -1 }
                for (i in 0 until size) {
                    var slot = hash(data[i * 3], data[i * 3 + 1], data[i * 3 + 2]) and (table.size - 1)
                    while (table[slot] >= 0) slot = (slot + 1) and (table.size - 1)
                    table[slot] = i
                }
            }

            fun toDoubles(): DoubleArray = DoubleArray(size * 3) { data[it].toDouble() }
        }

        /** The stored hull of [meshPath] or a fresh one (stored for next time). Blocking. */
        fun load(meshPath: String): MeshHull {
            read(hullPath(meshPath))?.let { return it }
            val hull = compute(meshPath)
            runCatching { write(hullPath(meshPath), hull) }
            return hull
        }

        fun write(path: String, hull: MeshHull) {
            val text = buildString {
                append(MAGIC).append(' ').append(hull.triangles).append(' ').append(hull.count).append('\n')
                for (i in 0 until hull.count) {
                    append(hull.vertices[i * 3]).append(' ').append(hull.vertices[i * 3 + 1]).append(' ').append(hull.vertices[i * 3 + 2]).append('\n')
                }
            }
            val temp = "$path.tmp"
            Files.writeText(path = temp, text = text)
            Files.move(from = temp, to = path)
        }

        private fun read(path: String): MeshHull? {
            val lines = Files.readText(path)?.lines() ?: return null
            return runCatching {
                val head = lines.first().split(' ')
                if (head[0] != MAGIC) return null
                val count = head[2].toInt()
                val out = DoubleArray(count * 3)
                for (i in 0 until count) {
                    val parts = lines[i + 1].split(' ')
                    for (k in 0..2) out[i * 3 + k] = parts[k].toDouble()
                }
                MeshHull(vertices = out, triangles = head[1].toLong())
            }.getOrNull()
        }
    }
}
